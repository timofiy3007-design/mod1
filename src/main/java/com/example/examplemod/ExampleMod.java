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

import java.util.ArrayList;
import java.util.List;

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

        // Слои свечения: {полутолщина, прозрачность, примесь белого}
        private static final float[][] LAYERS = {
                {0.110F, 0.05F, 0.00F}, // внешнее мягкое свечение
                {0.070F, 0.10F, 0.00F}, // среднее свечение
                {0.045F, 0.22F, 0.10F}, // ореол
                {0.025F, 0.85F, 0.35F}, // цветное тело трубки
                {0.012F, 1.00F, 0.90F}  // белое ядро
        };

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

            // Фаза 1: поиск целей (без GL)
            List<Target> targets = new ArrayList<>();
            for (AbstractClientPlayerEntity player : world.players()) {
                if (player == null || !player.isAlive()) continue;
                if (!player.hasEffect(Effects.INVISIBILITY)) continue;

                double dx = player.getX() - player.xo;
                double dy = player.getY() - player.yo;
                double dz = player.getZ() - player.zo;
                double px, py, pz;
                if (dx * dx + dy * dy + dz * dz > 16.0D) {
                    // телепорт – без интерполяции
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
            float time = (System.currentTimeMillis() % 5000L) / 5000.0F;
            float pulse = 0.85F + 0.15F * MathHelper.sin(time * (float) (Math.PI * 2.0) * 5.0F);

            setupState();
            try {
                Tessellator tess = Tessellator.getInstance();
                BufferBuilder b = tess.getBuilder();

                for (Target t : targets) {
                    matrix.pushPose();
                    matrix.translate(t.pos.getX() - cam.x, t.pos.getY() - cam.y, t.pos.getZ() - cam.z);
                    Matrix4f m = matrix.last().pose();

                    float hueBase = time + (t.pos.getX() + t.pos.getZ()) * 0.05F;

                    b.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);

                    // Лёгкая заливка верхней грани
                    topFill(b, m, t.box, hueBase, 0.16F * pulse);

                    // Неоновый каркас: 12 рёбер, слои от внешнего к внутреннему
                    for (float[] layer : LAYERS) {
                        wireframe(b, m, t.box, hueBase, layer[0], layer[1] * pulse, layer[2]);
                    }

                    tess.end();
                    matrix.popPose();
                }
            } catch (Throwable ignored) {
                // рендер не должен ронять игру
            } finally {
                restoreState();
            }
        }

        // ---------- Поиск блока под игроком ----------

        private static Target findTarget(ClientWorld world, double x, double y, double z) {
            int bx = MathHelper.floor(x);
            int bz = MathHelper.floor(z);
            int startY = MathHelper.floor(y - 0.001D);
            if (startY < 0) return null;
            if (startY > 255) startY = 255;

            // чанк не загружен – не рисуем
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
            // аддитивное смешивание = эффект свечения
            RenderSystem.blendFunc(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE);
            RenderSystem.enableDepthTest();       // не видно сквозь блоки
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.depthMask(false);        // свечение не пишет в буфер глубины
            RenderSystem.disableCull();
            RenderSystem.disableAlphaTest();
            RenderSystem.disableLighting();
            RenderSystem.enablePolygonOffset();
            RenderSystem.polygonOffset(-1.0F, -1.0F);
        }

        private static void restoreState() {
            RenderSystem.disablePolygonOffset();
            RenderSystem.depthMask(true);
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.enableAlphaTest();
            RenderSystem.enableCull();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableBlend();
            RenderSystem.enableTexture();
        }

        // ---------- Геометрия ----------

        /** Вершина: цвет радуги по позиции + примесь белого. */
        private static void vert(BufferBuilder b, Matrix4f m, float x, float y, float z,
                                 float hueBase, float alpha, float white) {
            float h = hueBase + (x + y + z) * 0.30F;
            h -= (float) Math.floor(h);
            int rgb = MathHelper.hsvToRgb(h, 0.90F, 1.0F);
            float r = ((rgb >> 16) & 0xFF) / 255.0F;
            float g = ((rgb >> 8) & 0xFF) / 255.0F;
            float bl = (rgb & 0xFF) / 255.0F;
            r += (1.0F - r) * white;
            g += (1.0F - g) * white;
            bl += (1.0F - bl) * white;
            b.vertex(m, x, y, z).color(r, g, bl, MathHelper.clamp(alpha, 0.0F, 1.0F)).endVertex();
        }

        private static void quad(BufferBuilder b, Matrix4f m, float hue, float a, float w,
                                 float x1, float y1, float z1, float x2, float y2, float z2,
                                 float x3, float y3, float z3, float x4, float y4, float z4) {
            vert(b, m, x1, y1, z1, hue, a, w);
            vert(b, m, x2, y2, z2, hue, a, w);
            vert(b, m, x3, y3, z3, hue, a, w);
            vert(b, m, x4, y4, z4, hue, a, w);
        }

        /** Параллелепипед (трубка одного ребра). */
        private static void beam(BufferBuilder b, Matrix4f m, float hue, float a, float w,
                                 float x0, float y0, float z0, float x1, float y1, float z1) {
            quad(b, m, hue, a, w, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0); // верх
            quad(b, m, hue, a, w, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1); // низ
            quad(b, m, hue, a, w, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0); // север
            quad(b, m, hue, a, w, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1); // юг
            quad(b, m, hue, a, w, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0); // запад
            quad(b, m, hue, a, w, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1); // восток
        }

        /** Ребро между двумя точками, расширенное на t во все стороны. */
        private static void edge(BufferBuilder b, Matrix4f m, float hue, float t, float a, float w,
                                 float ax, float ay, float az, float bx, float by, float bz) {
            beam(b, m, hue, a, w,
                    Math.min(ax, bx) - t, Math.min(ay, by) - t, Math.min(az, bz) - t,
                    Math.max(ax, bx) + t, Math.max(ay, by) + t, Math.max(az, bz) + t);
        }

        private static void wireframe(BufferBuilder b, Matrix4f m, AxisAlignedBB bb, float hue,
                                      float t, float a, float w) {
            float x0 = (float) bb.minX, y0 = (float) bb.minY, z0 = (float) bb.minZ;
            float x1 = (float) bb.maxX, y1 = (float) bb.maxY, z1 = (float) bb.maxZ;

            // нижняя рамка
            edge(b, m, hue, t, a, w, x0, y0, z0, x1, y0, z0);
            edge(b, m, hue, t, a, w, x1, y0, z0, x1, y0, z1);
            edge(b, m, hue, t, a, w, x1, y0, z1, x0, y0, z1);
            edge(b, m, hue, t, a, w, x0, y0, z1, x0, y0, z0);
            // верхняя рамка
            edge(b, m, hue, t, a, w, x0, y1, z0, x1, y1, z0);
            edge(b, m, hue, t, a, w, x1, y1, z0, x1, y1, z1);
            edge(b, m, hue, t, a, w, x1, y1, z1, x0, y1, z1);
            edge(b, m, hue, t, a, w, x0, y1, z1, x0, y1, z0);
            // вертикальные рёбра
            edge(b, m, hue, t, a, w, x0, y0, z0, x0, y1, z0);
            edge(b, m, hue, t, a, w, x1, y0, z0, x1, y1, z0);
            edge(b, m, hue, t, a, w, x1, y0, z1, x1, y1, z1);
            edge(b, m, hue, t, a, w, x0, y0, z1, x0, y1, z1);
        }

        private static void topFill(BufferBuilder b, Matrix4f m, AxisAlignedBB bb, float hue, float a) {
            float x0 = (float) bb.minX, z0 = (float) bb.minZ;
            float x1 = (float) bb.maxX, z1 = (float) bb.maxZ;
            float y = (float) bb.maxY + 0.004F;
            quad(b, m, hue, a, 0.0F, x0, y, z0, x0, y, z1, x1, y, z1, x1, y, z0);
        }
    }
}