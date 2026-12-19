package com.example.examplemod;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.block.BlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.AbstractClientPlayerEntity;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.potion.Effects;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.vector.Matrix4f;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.network.FMLNetworkConstants;
import org.apache.commons.lang3.tuple.Pair;
import org.lwjgl.opengl.GL11;

@Mod(ExampleMod.MODID)
public class ExampleMod {
    public static final String MODID = "examplemod";

    public ExampleMod() {
        // Клиентский мод: сервер его не требует
        ModLoadingContext.get().registerExtensionPoint(
                ExtensionPoint.DISPLAYTEST,
                () -> Pair.of(() -> FMLNetworkConstants.IGNORESERVERONLY, (remote, isServer) -> true)
        );
    }

    @Mod.EventBusSubscriber(modid = MODID, value = Dist.CLIENT)
    public static class ClientEvents {

        /** Результат поиска блока под игроком. */
        private static final class Target {
            final BlockPos pos;
            final AxisAlignedBB box; // локальные координаты внутри блока

            Target(BlockPos pos, AxisAlignedBB box) {
                this.pos = pos;
                this.box = box;
            }
        }

        @SubscribeEvent
        public static void onRenderWorldLast(RenderWorldLastEvent event) {
            Minecraft mc = Minecraft.getInstance();
            ClientWorld world = mc.level;
            if (world == null || mc.player == null || mc.gameRenderer == null) return;

            float partialTicks = event.getPartialTicks();
            MatrixStack matrix = event.getMatrixStack();
            Vector3d cam = mc.gameRenderer.getMainCamera().getPosition();

            // Фаза 1: собираем цели (без каких-либо GL-вызовов)
            java.util.List<Target> targets = new java.util.ArrayList<>();
            for (AbstractClientPlayerEntity player : world.players()) {
                if (player == null || !player.isAlive()) continue;
                if (!player.hasEffect(Effects.INVISIBILITY)) continue;

                double px, py, pz;
                double dx = player.getX() - player.xo;
                double dy = player.getY() - player.yo;
                double dz = player.getZ() - player.zo;
                if (dx * dx + dy * dy + dz * dz > 16.0D) {
                    // Телепорт: без интерполяции
                    px = player.getX();
                    py = player.getY();
                    pz = player.getZ();
                } else {
                    px = MathHelper.lerp(partialTicks, player.xo, player.getX());
                    py = MathHelper.lerp(partialTicks, player.yo, player.getY());
                    pz = MathHelper.lerp(partialTicks, player.zo, player.getZ());
                }

                Target t = findTarget(world, px, py, pz);
                if (t != null) targets.add(t);
            }
            if (targets.isEmpty()) return;

            // Фаза 2: рендер
            float time = (System.currentTimeMillis() % 4000L) / 4000.0F;
            float pulse = 0.5F + 0.5F * MathHelper.sin(time * (float) (Math.PI * 2.0) * 4.0F);

            setupState();
            try {
                Tessellator tess = Tessellator.getInstance();
                BufferBuilder b = tess.getBuilder();

                for (Target t : targets) {
                    matrix.pushPose();
                    matrix.translate(t.pos.getX() - cam.x, t.pos.getY() - cam.y, t.pos.getZ() - cam.z);
                    Matrix4f m = matrix.last().pose();

                    float hueBase = time + (t.pos.getX() + t.pos.getY() + t.pos.getZ()) * 0.07F;
                    AxisAlignedBB bx = t.box;

                    // 1) Свечение: несколько расширяющихся полупрозрачных оболочек
                    b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
                    for (int i = 0; i < 5; i++) {
                        float g = 0.015F + i * 0.05F;
                        float a = (0.20F - i * 0.035F) * (0.8F + 0.4F * pulse);
                        box(b, m, bx.inflate(g), hueBase, a, a);
                    }
                    // 2) Яркая заливка
                    float fillSide = 0.38F + 0.22F * pulse;
                    float fillTop = 0.60F + 0.25F * pulse;
                    box(b, m, bx.inflate(0.003D), hueBase, fillTop, fillSide);
                    tess.end();

                    // 3) Неоновая обводка: цветная толстая + белое ядро
                    RenderSystem.lineWidth(6.0F);
                    b.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                    edges(b, m, bx.inflate(0.012D), hueBase, 0.55F, false);
                    tess.end();

                    RenderSystem.lineWidth(3.0F);
                    b.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                    edges(b, m, bx.inflate(0.006D), hueBase, 1.0F, false);
                    tess.end();

                    RenderSystem.lineWidth(1.5F);
                    b.begin(GL11.GL_LINES, DefaultVertexFormats.POSITION_COLOR);
                    edges(b, m, bx.inflate(0.006D), hueBase, 0.9F, true); // белое ядро
                    tess.end();

                    matrix.popPose();
                }
            } finally {
                restoreState();
            }
        }

        // ---------- Поиск блока ----------

        private static Target findTarget(ClientWorld world, double x, double y, double z) {
            int bx = MathHelper.floor(x);
            int bz = MathHelper.floor(z);
            int startY = MathHelper.floor(y - 0.001D);
            if (startY < 0) return null;
            if (startY > 255) startY = 255;

            // Чанк не загружен – ничего не рисуем
            if (world.getChunk(bx >> 4, bz >> 4, ChunkStatus.FULL, false) == null) return null;

            BlockPos.Mutable pos = new BlockPos.Mutable();
            for (int by = startY; by >= 0; by--) {
                pos.set(bx, by, bz);
                BlockState state = world.getBlockState(pos);

                VoxelShape shape = state.getCollisionShape(world, pos);
                if (!shape.isEmpty()) {
                    return new Target(pos.immutable(), shape.bounds());
                }
                if (!state.getFluidState().isEmpty()) {
                    float h = state.getFluidState().getHeight(world, pos);
                    if (h <= 0.0F) h = 1.0F;
                    return new Target(pos.immutable(), new AxisAlignedBB(0, 0, 0, 1, h, 1));
                }
            }
            return null;
        }

        // ---------- GL состояние ----------

        private static void setupState() {
            RenderSystem.disableTexture();
            RenderSystem.enableBlend();
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE); // аддитивный «неон»
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();
            RenderSystem.disableAlphaTest();
            RenderSystem.disableLighting();
            RenderSystem.depthMask(false);
        }

        private static void restoreState() {
            RenderSystem.lineWidth(1.0F);
            RenderSystem.depthMask(true);
            RenderSystem.enableAlphaTest();
            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableTexture();
        }

        // ---------- Геометрия ----------

        private static void v(BufferBuilder b, Matrix4f m, float x, float y, float z,
                              float hueBase, float alpha, boolean white) {
            int r, g, bl;
            if (white) {
                r = 255; g = 255; bl = 255;
            } else {
                float h = hueBase + (x + y + z) * 0.25F;
                h -= (float) Math.floor(h);
                int rgb = MathHelper.hsvToRgb(h, 1.0F, 1.0F);
                r = (rgb >> 16) & 0xFF;
                g = (rgb >> 8) & 0xFF;
                bl = rgb & 0xFF;
            }
            int a = (int) (MathHelper.clamp(alpha, 0.0F, 1.0F) * 255.0F);
            b.vertex(m, x, y, z).color(r, g, bl, a).endVertex();
        }

        private static void quad(BufferBuilder b, Matrix4f m, float hue, float a,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float x3, float y3, float z3, float x4, float y4, float z4) {
            v(b, m, x1, y1, z1, hue, a, false);
            v(b, m, x2, y2, z2, hue, a, false);
            v(b, m, x3, y3, z3, hue, a, false);
            v(b, m, x4, y4, z4, hue, a, false);
        }

        private static void box(BufferBuilder b, Matrix4f m, AxisAlignedBB bb, float hue,
                                float alphaTop, float alphaSide) {
            float x0 = (float) bb.minX, y0 = (float) bb.minY, z0 = (float) bb.minZ;
            float x1 = (float) bb.maxX, y1 = (float) bb.maxY, z1 = (float) bb.maxZ;

            quad(b, m, hue, alphaTop, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0); // верх
            quad(b, m, hue, alphaSide, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1); // низ
            quad(b, m, hue, alphaSide, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0); // север
            quad(b, m, hue, alphaSide, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1); // юг
            quad(b, m, hue, alphaSide, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0); // запад
            quad(b, m, hue, alphaSide, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1); // восток
        }

        private static void line(BufferBuilder b, Matrix4f m, float hue, float a, boolean white,
                                 float x1, float y1, float z1, float x2, float y2, float z2) {
            v(b, m, x1, y1, z1, hue, a, white);
            v(b, m, x2, y2, z2, hue, a, white);
        }

        private static void edges(BufferBuilder b, Matrix4f m, AxisAlignedBB bb, float hue,
                                  float a, boolean white) {
            float x0 = (float) bb.minX, y0 = (float) bb.minY, z0 = (float) bb.minZ;
            float x1 = (float) bb.maxX, y1 = (float) bb.maxY, z1 = (float) bb.maxZ;

            // нижняя рамка
            line(b, m, hue, a, white, x0, y0, z0, x1, y0, z0);
            line(b, m, hue, a, white, x1, y0, z0, x1, y0, z1);
            line(b, m, hue, a, white, x1, y0, z1, x0, y0, z1);
            line(b, m, hue, a, white, x0, y0, z1, x0, y0, z0);
            // верхняя рамка
            line(b, m, hue, a, white, x0, y1, z0, x1, y1, z0);
            line(b, m, hue, a, white, x1, y1, z0, x1, y1, z1);
            line(b, m, hue, a, white, x1, y1, z1, x0, y1, z1);
            line(b, m, hue, a, white, x0, y1, z1, x0, y1, z0);
            // вертикальные рёбра
            line(b, m, hue, a, white, x0, y0, z0, x0, y1, z0);
            line(b, m, hue, a, white, x1, y0, z0, x1, y1, z0);
            line(b, m, hue, a, white, x1, y0, z1, x1, y1, z1);
            line(b, m, hue, a, white, x0, y0, z1, x0, y1, z1);
        }
    }
}