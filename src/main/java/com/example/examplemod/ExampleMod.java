package com.example.examplemod;

import com.mojang.blaze3d.matrix.MatrixStack;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.player.AbstractClientPlayerEntity;
import net.minecraft.client.renderer.IRenderTypeBuffer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.WorldRenderer;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.block.BlockState;
import net.minecraft.potion.Effects;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.network.FMLNetworkConstants;
import org.apache.commons.lang3.tuple.Pair;

@Mod(ExampleMod.MODID)
public class ExampleMod {
    public static final String MODID = "examplemod";

    public ExampleMod() {
        // Мод клиентский: не требуется на сервере, можно заходить на любые сервера
        ModLoadingContext.get().registerExtensionPoint(
                ExtensionPoint.DISPLAYTEST,
                () -> Pair.of(() -> FMLNetworkConstants.IGNORESERVERONLY, (remote, isServer) -> true)
        );
    }

    // Автоматическая регистрация статических обработчиков событий только на клиенте
    @Mod.EventBusSubscriber(modid = MODID, value = Dist.CLIENT)
    public static class ClientEvents {

        @SubscribeEvent
        public static void onRenderWorldLast(RenderWorldLastEvent event) {
            Minecraft mc = Minecraft.getInstance();
            ClientWorld world = mc.level;
            if (world == null || mc.player == null) return;

            float partialTicks = event.getPartialTicks();
            MatrixStack matrix = event.getMatrixStack();
            Vector3d cam = mc.gameRenderer.getMainCamera().getPosition();

            IRenderTypeBuffer.Impl buffer = mc.renderBuffers().bufferSource();

            // Радужный цвет, плавно меняющийся со временем (полный круг за 3 секунды)
            float hue = (System.currentTimeMillis() % 3000L) / 3000.0F;
            int rgb = MathHelper.hsvToRgb(hue, 1.0F, 1.0F);
            float r = ((rgb >> 16) & 0xFF) / 255.0F;
            float g = ((rgb >> 8) & 0xFF) / 255.0F;
            float b = (rgb & 0xFF) / 255.0F;

            boolean drewAnything = false;

            matrix.pushPose();
            // Переходим в систему координат мира относительно камеры
            matrix.translate(-cam.x, -cam.y, -cam.z);

            for (AbstractClientPlayerEntity player : world.players()) {
                if (!player.hasEffect(Effects.INVISIBILITY)) continue;

                // Интерполированная позиция игрока для плавности
                double px = MathHelper.lerp(partialTicks, player.xo, player.getX());
                double py = MathHelper.lerp(partialTicks, player.yo, player.getY());
                double pz = MathHelper.lerp(partialTicks, player.zo, player.getZ());

                BlockPos groundPos = findTopBlockBelow(world, px, py, pz);
                if (groundPos == null) continue;

                BlockState state = world.getBlockState(groundPos);
                VoxelShape shape = state.getCollisionShape(world, groundPos);
                if (shape.isEmpty()) continue;

                AxisAlignedBB box = shape.bounds().move(groundPos);

                // Рисуем несколько обводок с небольшим смещением, чтобы линия выглядела толще
                for (int i = 0; i < 3; i++) {
                    double grow = 0.002D + i * 0.004D;
                    WorldRenderer.renderLineBox(
                            matrix,
                            buffer.getBuffer(RenderType.lines()),
                            box.inflate(grow),
                            r, g, b, 1.0F
                    );
                }
                drewAnything = true;
            }

            matrix.popPose();

            if (drewAnything) {
                // Отключаем тест глубины, чтобы обводка была видна даже сквозь блоки
                RenderSystem.disableDepthTest();
                RenderSystem.lineWidth(4.0F);
                buffer.endBatch(RenderType.lines());
                RenderSystem.enableDepthTest();
            }
        }

        /**
         * Ищет самый верхний твёрдый блок строго под игроком (по вертикали).
         */
        private static BlockPos findTopBlockBelow(ClientWorld world, double x, double y, double z) {
            int bx = MathHelper.floor(x);
            int bz = MathHelper.floor(z);
            int startY = MathHelper.floor(y - 0.001D); // если игрок стоит на блоке, берём блок под ногами

            BlockPos.Mutable pos = new BlockPos.Mutable();
            for (int by = startY; by >= 0; by--) {
                pos.set(bx, by, bz);
                BlockState state = world.getBlockState(pos);
                if (!state.getCollisionShape(world, pos).isEmpty()) {
                    return pos.immutable();
                }
            }
            return null;
        }
    }
}