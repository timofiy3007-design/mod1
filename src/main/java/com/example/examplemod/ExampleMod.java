package com.ween.neontrace;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.mojang.blaze3d.matrix.MatrixStack;

import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.button.Button;
import net.minecraft.client.renderer.ActiveRenderInfo;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.client.settings.ParticleStatus;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.particles.IParticleData;
import net.minecraft.particles.ParticleTypes;
import net.minecraft.particles.RedstoneParticleData;
import net.minecraft.potion.EffectInstance;
import net.minecraft.potion.Effects;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.shapes.ISelectionContext;
import net.minecraft.util.math.shapes.VoxelShape;
import net.minecraft.util.math.shapes.VoxelShapes;
import net.minecraft.util.math.vector.Matrix4f;
import net.minecraft.util.math.vector.Vector3d;
import net.minecraft.util.text.StringTextComponent;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.IChunk;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.common.ForgeConfigSpec.BooleanValue;
import net.minecraftforge.common.ForgeConfigSpec.DoubleValue;
import net.minecraftforge.common.ForgeConfigSpec.EnumValue;
import net.minecraftforge.common.ForgeConfigSpec.IntValue;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.world.WorldEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ExtensionPoint;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;
import net.minecraftforge.fml.loading.FMLEnvironment;
import net.minecraftforge.fml.network.FMLNetworkConstants;

import org.apache.commons.lang3.tuple.Pair;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GLCapabilities;

import java.nio.Buffer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.lwjgl.opengl.GL11.*;

// 01 / 23  ExampleMod
/**
 * NeonTrace для Minecraft Forge 1.16.5, Java 8.
 * Весь код мода находится в этом файле. Пакет задаётся только первой строкой.
 * MOD_ID должен совпадать с modId в META-INF/mods.toml.
 */
@Mod(ExampleMod.MOD_ID)
public final class ExampleMod {
    public static final String MOD_ID = "neontrace";

    public ExampleMod() {
        ModLoadingContext context = ModLoadingContext.get();
        context.registerExtensionPoint(ExtensionPoint.DISPLAYTEST, () ->
            Pair.of(() -> FMLNetworkConstants.IGNORESERVERONLY,
                    (remoteVersion, isNetwork) -> true));

        if (FMLEnvironment.dist == Dist.CLIENT) {
            context.registerConfig(ModConfig.Type.CLIENT,
                    ClientConfig.INSTANCE.spec, MOD_ID + "-client.toml");
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Профили эффектов и настройки клиента
    // ──────────────────────────────────────────────────────────────────────────

    // 02 / 23  EffectPreset
    public enum EffectPreset {
        NEON(6, 256, EnumSet.of(
                Effect.OUTLINE, Effect.GLOW, Effect.FILL, Effect.CHASERS, Effect.BREATH, Effect.CORNER_SPARKS,
                Effect.FLASH, Effect.SHOCKWAVE, Effect.SHATTER, Effect.PARTICLES)),

        RAINBOW(6, 800, EnumSet.of(
                Effect.OUTLINE, Effect.GLOW, Effect.FILL, Effect.SCAN, Effect.CHASERS, Effect.BREATH, Effect.CORNER_SPARKS,
                Effect.HOVER, Effect.RINGS, Effect.RIPPLES, Effect.TRAIL, Effect.FLASH, Effect.SHOCKWAVE, Effect.SHATTER,
                Effect.PARTICLES)),

        MINIMAL(1, 0, EnumSet.of(Effect.OUTLINE)),

        // Частицы, переданные world.addParticle, нельзя отозвать при выходе за 40 блоков.
        // Поэтому даже здесь они включаются только явным mode = "ON".
        MAXIMUM(6, 2000, EnumSet.complementOf(EnumSet.of(Effect.VANILLA_PARTICLES))),

        PERFORMANCE(3, 64, EnumSet.of(Effect.OUTLINE, Effect.GLOW, Effect.BREATH, Effect.PARTICLES));

        public enum Effect {
            OUTLINE, GLOW, FILL, SCAN, CHASERS, BREATH, CORNER_SPARKS,
            HOVER, RINGS, RIPPLES, HELIX, BEAM, TRAIL, ORBS, FLASH,
            SHOCKWAVE, SHATTER, LABEL, PARTICLES, VANILLA_PARTICLES
        }

        private static final EffectPreset[] ORDER = values();

        public final int layers;
        public final int particleBudget;
        private final EnumSet<Effect> effects;

        EffectPreset(int layers, int particleBudget, EnumSet<Effect> effects) {
            this.layers = layers;
            this.particleBudget = particleBudget;
            this.effects = effects;
        }

        public boolean includes(Effect effect) {
            return effects.contains(effect);
        }

        public EffectPreset next() {
            return ORDER[(ordinal() + 1) % ORDER.length];
        }
    }

    // 03 / 23  ClientConfig
    public static final class ClientConfig {
        public enum ColorMode { RAINBOW, PULSE, STATIC, GRADIENT }
        public enum Mode { AUTO, ON, OFF }

        public static final int PARTICLE_CAPACITY = 2000;
        public static final int TRAIL_CAPACITY = 32;
        public static final int PLAYER_CAPACITY = 64;
        public static final int MAX_DISTANCE = 40;

        private static final EffectPreset.Effect[] EFFECTS = EffectPreset.Effect.values();
        public static final ClientConfig INSTANCE = new ClientConfig();

        public final ForgeConfigSpec spec;
        public final BooleanValue enabled, showSelf, compatibilityMode;
        public final EnumValue<EffectPreset> preset;
        public final EnumValue<ColorMode> colorMode;
        public final IntValue maxDistance, searchDepth, maxPlayers;
        public final IntValue maxParticles, trailLength, vanillaPerTick;
        public final IntValue primaryRgb, secondaryRgb;
        public final IntValue fadeInTicks, fadeOutTicks, graceTicks;
        public final DoubleValue brightness, thickness, speed, fillAlpha;

        private final EffectOptions[] effects = new EffectOptions[EFFECTS.length];

        private ClientConfig() {
            ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();

            b.push("general");
            enabled = b.define("enabled", true);
            showSelf = b.define("showSelf", true);
            compatibilityMode = b.define("compatibilityMode", false);
            preset = b.defineEnum("preset", EffectPreset.NEON);
            b.pop();

            b.push("limits");
            maxDistance = b.defineInRange("maxDistance", MAX_DISTANCE, 1, MAX_DISTANCE);
            searchDepth = b.defineInRange("searchDepth", 64, 1, 256);
            maxPlayers = b.defineInRange("maxPlayers", 8, 1, PLAYER_CAPACITY);
            maxParticles = b.comment("-1 = preset, 0 = off")
                    .defineInRange("maxParticles", -1, -1, PARTICLE_CAPACITY);
            vanillaPerTick = b.defineInRange("vanillaPerTick", 4, 0, 64);
            trailLength = b.defineInRange("trailLength", 8, 0, TRAIL_CAPACITY);
            b.pop();

            b.push("appearance");
            colorMode = b.defineEnum("colorMode", ColorMode.RAINBOW);
            primaryRgb = b.defineInRange("primaryRgb", 0x00E5FF, 0, 0xFFFFFF);
            secondaryRgb = b.defineInRange("secondaryRgb", 0xFF2299, 0, 0xFFFFFF);
            brightness = b.defineInRange("brightness", 1.0, 0.0, 3.0);
            thickness = b.defineInRange("thickness", 0.015, 0.002, 0.08);
            speed = b.defineInRange("speed", 1.0, 0.0, 5.0);
            fillAlpha = b.defineInRange("fillAlpha", 0.16, 0.0, 1.0);
            b.pop();

            b.push("transitions");
            fadeInTicks = b.defineInRange("fadeInTicks", 8, 1, 100);
            fadeOutTicks = b.defineInRange("fadeOutTicks", 12, 1, 100);
            graceTicks = b.defineInRange("graceTicks", 2, 0, 10);
            b.pop();

            b.push("effects");
            for (EffectPreset.Effect effect : EFFECTS) {
                b.push(effect.name().toLowerCase(Locale.ROOT));
                effects[effect.ordinal()] = new EffectOptions(b);
                b.pop();
            }
            b.pop();
            spec = b.build();
        }

        private static final class EffectOptions {
            final EnumValue<Mode> mode;
            final DoubleValue intensity, speed;

            EffectOptions(ForgeConfigSpec.Builder b) {
                mode = b.defineEnum("mode", Mode.AUTO);
                intensity = b.defineInRange("intensity", 1.0, 0.0, 3.0);
                speed = b.defineInRange("speed", 1.0, 0.0, 5.0);
            }
        }

        // Вызывать на клиентском потоке после загрузки или изменения конфига.
        public Snapshot snapshot() {
            return new Snapshot(this);
        }

        public static final class Snapshot {
            public final boolean enabled, showSelf, compatibilityMode;
            public final EffectPreset preset;
            public final ColorMode colorMode;
            public final int maxDistance, searchDepth, maxPlayers, layers;
            public final int maxParticles, trailLength, vanillaPerTick;
            public final int primaryRgb, secondaryRgb;
            public final int fadeInTicks, fadeOutTicks, graceTicks;
            public final float brightness, thickness, speed, fillAlpha;

            private final float[] intensities = new float[EFFECTS.length];
            private final float[] speeds = new float[EFFECTS.length];

            private Snapshot(ClientConfig c) {
                enabled = c.enabled.get();
                showSelf = c.showSelf.get();
                compatibilityMode = c.compatibilityMode.get();
                preset = c.preset.get();
                colorMode = c.colorMode.get();
                maxDistance = Math.max(1, Math.min(MAX_DISTANCE, c.maxDistance.get()));
                searchDepth = c.searchDepth.get();
                maxPlayers = c.maxPlayers.get();
                trailLength = c.trailLength.get();
                vanillaPerTick = c.vanillaPerTick.get();
                primaryRgb = c.primaryRgb.get();
                secondaryRgb = c.secondaryRgb.get();
                fadeInTicks = c.fadeInTicks.get();
                fadeOutTicks = c.fadeOutTicks.get();
                graceTicks = c.graceTicks.get();
                brightness = c.brightness.get().floatValue();
                thickness = c.thickness.get().floatValue();
                speed = c.speed.get().floatValue();
                fillAlpha = c.fillAlpha.get().floatValue();

                for (EffectPreset.Effect effect : EFFECTS) {
                    int i = effect.ordinal();
                    EffectOptions option = c.effects[i];
                    Mode mode = option.mode.get();
                    boolean active = mode == Mode.ON
                            || (mode == Mode.AUTO && preset.includes(effect));
                    intensities[i] = active ? option.intensity.get().floatValue() : 0f;
                    speeds[i] = speed * option.speed.get().floatValue();
                }

                int count = active(EffectPreset.Effect.GLOW) ? Math.max(3, preset.layers) : 1;
                layers = compatibilityMode ? Math.min(3, count) : count;

                // Искры и рассыпание используют тот же пул, но включаются независимо.
                boolean usesPool = active(EffectPreset.Effect.PARTICLES) || active(EffectPreset.Effect.SHATTER)
                        || active(EffectPreset.Effect.CORNER_SPARKS);
                int limit = c.maxParticles.get();
                if (limit < 0) {
                    limit = preset.particleBudget;
                    if (limit == 0 && usesPool) {
                        limit = EffectPreset.NEON.particleBudget;
                    }
                }
                maxParticles = usesPool ? limit : 0;
            }

            public boolean inRange(double distanceSquared) {
                return enabled && distanceSquared >= 0.0
                        && distanceSquared <= (double) maxDistance * maxDistance;
            }

            public boolean active(EffectPreset.Effect effect) {
                return intensities[effect.ordinal()] > 0f;
            }

            public float intensity(EffectPreset.Effect effect) {
                return intensities[effect.ordinal()];
            }

            public float speed(EffectPreset.Effect effect) {
                return speeds[effect.ordinal()];
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Запуск клиента, события, клавиши и меню
    // ──────────────────────────────────────────────────────────────────────────

    // 04 / 23  ClientBootstrap
    @Mod.EventBusSubscriber(modid = ExampleMod.MOD_ID, value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ClientBootstrap {
        private static volatile ModConfig file;
        private static final AtomicBoolean DIRTY = new AtomicBoolean(true);

        private ClientBootstrap() {}

        @SubscribeEvent
        public static void setup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> {
                KeyBindings.register();
                MinecraftForge.EVENT_BUS.register(new ClientEvents());
            });
        }

        @SubscribeEvent
        public static void loaded(ModConfig.Loading e) { changed(e.getConfig()); }

        @SubscribeEvent
        public static void reloaded(ModConfig.Reloading e) { changed(e.getConfig()); }

        private static void changed(ModConfig config) {
            if (config.getSpec() == ClientConfig.INSTANCE.spec) {
                file = config;
                DIRTY.set(true);
            }
        }

        static ClientConfig.Snapshot read(ClientConfig.Snapshot previous) {
            ClientConfig c = ClientConfig.INSTANCE;
            if (!c.spec.isLoaded()) return null;
            if (!DIRTY.getAndSet(false) && previous != null) return previous;
            try {
                return c.snapshot();
            } catch (RuntimeException ex) {
                DIRTY.set(true);
                throw ex;
            }
        }

        static void save() {
            DIRTY.set(true);
            ClientConfig.INSTANCE.spec.save();
        }

        static void reload() {
            ModConfig config = file;
            if (config == null) throw new IllegalStateException("Client config is not loaded");
            CommentedConfig data = config.getConfigData();
            if (!(data instanceof CommentedFileConfig)) {
                throw new IllegalStateException("No client config file");
            }
            ((CommentedFileConfig) data).load();
            config.getSpec().setConfig(data);
            config.getSpec().afterReload();
            DIRTY.set(true);
        }
    }

    // 05 / 23  ClientEvents
    public static final class ClientEvents {
        private final InvisibleTracker tracker = new InvisibleTracker();
        private final ParticleSystem particles = new ParticleSystem();
        private final RenderFrame frame = new RenderFrame();
        private final NeonRenderer neon = new NeonRenderer();
        private final EffectRenderer extra = new EffectRenderer();
        private final LabelRenderer labels = new LabelRenderer();
        private final RenderGuard controls = new RenderGuard("settings");
        private final RenderGuard tracking = new RenderGuard("tracking");
        private final RenderGuard custom = new RenderGuard("particle update");
        private final RenderGuard vanilla = new RenderGuard("vanilla particles");
        private final RenderGuard render = new RenderGuard("geometry");
        private final RenderGuard accents = new RenderGuard("effects");
        private final RenderGuard sprites = new RenderGuard("particle drawing");
        private final RenderGuard text = new RenderGuard("labels");
        private final TrackedPlayer[] visible = new TrackedPlayer[ClientConfig.PLAYER_CAPACITY];

        private ClientConfig.Snapshot cfg;
        private ClientWorld world;
        private PlayerEntity self;
        private long clock, time;
        private float partial;
        private int count;

        private void clear() {
            particles.clear();
            tracker.clear();
            frame.batch.discard();
            world = null;
            self = null;
            partial = 0;
            count = 0;
            for (int i=0;i<visible.length;i++) visible[i]=null;
        }

        private void resetGuards() {
            controls.reset();
            tracking.reset();
            custom.reset();
            vanilla.reset();
            render.reset();
            accents.reset();
            sprites.reset();
            text.reset();
        }

        private void leave() {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.isSameThread()) clear();
            else mc.execute(this::clear);
        }

        @SubscribeEvent public void logout(ClientPlayerNetworkEvent.LoggedOutEvent event) { leave(); }
        @SubscribeEvent public void respawn(ClientPlayerNetworkEvent.RespawnEvent event) { leave(); }

        @SubscribeEvent public void unload(WorldEvent.Unload event) {
            if (event.getWorld() instanceof ClientWorld) leave();
        }

        @SubscribeEvent public void tick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.END) return;
            clock++;
            Minecraft mc = Minecraft.getInstance();
            if (mc == null) {
                if (world != null) clear();
                return;
            }
            if (controls.ready(clock)) {
                try {
                    if (KeyBindings.poll(mc)) resetGuards();
                    cfg = ClientBootstrap.read(cfg);
                    controls.success();
                } catch (RuntimeException | LinkageError ex) {
                    if (controls.fail(clock,ex) && !(ex instanceof LinkageError)) {
                        try {
                            KeyBindings.notify(mc,KeyBindings.russian(mc) ?
                                    "Ошибка настроек, см. журнал" : "Settings error, check log");
                        } catch (RuntimeException | LinkageError notificationFailure) {
                            controls.fail(clock, notificationFailure);
                        }
                    }
                }
            }
            if (mc.level==null || mc.player==null || mc.options==null || cfg==null
                    || !cfg.enabled || !mc.player.isAlive() || mc.player.level!=mc.level) {
                if (world!=null) clear();
                return;
            }
            if (world!=mc.level || self!=mc.player) {
                clear();
                world=mc.level;
                self=mc.player;
            }
            if (!tracking.ready(clock)) return;
            try {
                if (!tracker.tick(world,self,cfg,mc.isPaused())) return;
                time=world.getGameTime();
                tracking.success();
            } catch (RuntimeException | LinkageError ex) {
                tracking.fail(clock,ex);
                clear();
                return;
            }
            if (custom.ready(clock)) {
                try {
                    particles.tick(tracker,cfg,time,mc.options.particles);
                    custom.success();
                } catch (RuntimeException | LinkageError ex) {
                    particles.clear();
                    custom.fail(clock,ex);
                }
            }
            if (vanilla.ready(clock)) {
                try {
                    particles.vanilla(world,tracker,cfg,mc.options.particles,time);
                    vanilla.success();
                } catch (RuntimeException | LinkageError ex) {
                    vanilla.fail(clock,ex);
                }
            }
        }

        @SubscribeEvent public void draw(RenderWorldLastEvent event) {
            if (world==null || cfg==null || !cfg.enabled || tracker.size()==0
                    || !render.ready(clock)) return;
            try {
                Minecraft mc=Minecraft.getInstance();
                if (mc==null || mc.level!=world || mc.player!=self || mc.options==null
                        || mc.gameRenderer==null || !self.isAlive()) return;
                ActiveRenderInfo camera=mc.gameRenderer.getMainCamera();
                MatrixStack stack=event.getMatrixStack();
                Matrix4f projection=event.getProjectionMatrix();
                if (camera==null || !camera.isInitialized() || stack==null || projection==null) return;
                Matrix4f pose=stack.last().pose();
                Vector3d eye=camera.getPosition();
                if (pose==null || eye==null) return;
                if (!mc.isPaused()) partial=AnimationUtil.clamp01(event.getPartialTicks());
                count=0;
                for (int i=0;i<tracker.size();i++) {
                    TrackedPlayer t=tracker.get(i);
                    if (t.canRender(world,self,cfg)) visible[count++]=t;
                }
                if (count==0) return;
                frame.prepare(cfg,time,partial,eye,pose,projection);
                for (int i=0;i<count;i++) {
                    if (dominant(i)) neon.draw(frame,visible[i]);
                }
                decorations(mc);
                frame.batch.flush(pose,cfg.compatibilityMode);
                render.success();
            } catch (RuntimeException | LinkageError ex) {
                render.fail(clock,ex);
            } finally {
                frame.batch.discard();
            }
        }

        private boolean dominant(int index) {
            TrackedPlayer t=visible[index];
            float a=t.alpha(partial)*t.target.heightAlpha();
            for (int i=0;i<count;i++) {
                if (i==index || !visible[i].target.sameBlock(t.target)) continue;
                float b=visible[i].alpha(partial)*visible[i].target.heightAlpha();
                if (b>a || (b==a && i<index)) return false;
            }
            return true;
        }

        private void decorations(Minecraft mc) {
            if (accents.ready(clock)) {
                try {
                    for (int i=0;i<count;i++) extra.draw(frame,visible[i]);
                    accents.success();
                } catch (RuntimeException | LinkageError ex) {
                    accents.fail(clock,ex);
                }
            }
            if (sprites.ready(clock)) {
                try {
                    particles.draw(frame,world,self,mc.options.particles);
                    sprites.success();
                } catch (RuntimeException | LinkageError ex) {
                    sprites.fail(clock,ex);
                }
            }
            if (cfg.active(EffectPreset.Effect.LABEL) && text.ready(clock)) {
                try {
                    for (int i=0;i<count;i++) {
                        int row=0;
                        for (int j=0;j<i;j++) {
                            if (visible[i].target.sameBlock(visible[j].target)) row++;
                        }
                        labels.draw(frame,visible[i],row);
                    }
                    text.success();
                } catch (RuntimeException | LinkageError ex) {
                    text.fail(clock,ex);
                }
            }
        }
    }

    // 06 / 23  KeyBindings
    public static final class KeyBindings {
        private static final KeyBinding TOGGLE = key("Toggle / Вкл. и выкл.", GLFW.GLFW_KEY_N);
        private static final KeyBinding PRESET = key("Preset / Пресет", GLFW.GLFW_KEY_J);
        private static final KeyBinding LOAD = key("Reload / Перечитать", GLFW.GLFW_KEY_K);
        private static final KeyBinding SCREEN = key("Settings / Настройки", GLFW.GLFW_KEY_O);

        private KeyBindings() {}

        private static KeyBinding key(String text, int code) {
            return new KeyBinding("NeonTrace " + text, code, "NeonTrace");
        }

        static void register() {
            ClientRegistry.registerKeyBinding(TOGGLE);
            ClientRegistry.registerKeyBinding(PRESET);
            ClientRegistry.registerKeyBinding(LOAD);
            ClientRegistry.registerKeyBinding(SCREEN);
        }

        private static boolean pressed(KeyBinding key) {
            boolean any = false;
            while (key.consumeClick()) any = true;
            return any;
        }

        static boolean russian(Minecraft mc) {
            return mc.options != null && "ru_ru".equalsIgnoreCase(mc.options.languageCode);
        }

        static void notify(Minecraft mc, String message) {
            if (mc.player != null) {
                mc.player.displayClientMessage(new StringTextComponent("NeonTrace • " + message), true);
            }
        }

        static boolean poll(Minecraft mc) {
            boolean toggle = pressed(TOGGLE), next = pressed(PRESET);
            boolean reload = pressed(LOAD), screen = pressed(SCREEN);
            ClientConfig c = ClientConfig.INSTANCE;
            if (mc.screen != null || mc.level == null || mc.player == null || !c.spec.isLoaded()) {
                return false;
            }
            boolean ru = russian(mc);
            if (reload) {
                ClientBootstrap.reload();
                notify(mc, ru ? "Настройки перечитаны" : "Settings reloaded");
            }
            if (toggle || next) {
                if (toggle) c.enabled.set(!c.enabled.get());
                if (next) c.preset.set(c.preset.get().next());
                ClientBootstrap.save();
                notify(mc, c.enabled.get() ? SettingsScreen.presetName(c.preset.get(), ru)
                        : (ru ? "Выключено" : "Off"));
            }
            if (screen) mc.setScreen(new SettingsScreen(ru));
            return reload;
        }
    }

    // 07 / 23  SettingsScreen
    public static final class SettingsScreen extends Screen {
        private final ClientConfig c = ClientConfig.INSTANCE;
        private final boolean ru;
        private String error;
        private int top;

        public SettingsScreen(boolean ru) {
            super(new StringTextComponent("NeonTrace"));
            this.ru = ru;
        }

        static String presetName(EffectPreset p, boolean ru) {
            switch (p) {
                case MINIMAL: return ru ? "Минимализм" : "Minimal";
                case PERFORMANCE: return ru ? "Быстрый" : "Performance";
                case RAINBOW: return ru ? "Радуга" : "Rainbow";
                case MAXIMUM: return ru ? "Максимум" : "Maximum";
                default: return ru ? "Неон" : "Neon";
            }
        }

        private String yes(boolean value) {
            return ru ? (value ? "Вкл" : "Выкл") : (value ? "On" : "Off");
        }

        private String colorName(ClientConfig.ColorMode mode) {
            switch (mode) {
                case GRADIENT: return ru ? "Градиент" : "Gradient";
                case STATIC: return ru ? "Один цвет" : "Static";
                case PULSE: return ru ? "Пульсация" : "Pulse";
                default: return ru ? "Радуга" : "Rainbow";
            }
        }

        private String text(int i) {
            switch (i) {
                case 0: return "NeonTrace  " + yes(c.enabled.get());
                case 1: return (ru ? "Стиль  " : "Style  ") + presetName(c.preset.get(), ru);
                case 2: return (ru ? "Радиус  " : "Range  ") + c.maxDistance.get();
                case 3: return (ru ? "Свой игрок  " : "Show self  ") + yes(c.showSelf.get());
                case 4: return (ru ? "Цвет  " : "Color  ") + colorName(c.colorMode.get());
                case 5: return (ru ? "Яркость  " : "Brightness  ") + Math.round(c.brightness.get()*100) + "%";
                case 6: return (ru ? "Толщина  " : "Width  ") + Math.round(c.thickness.get()*1000) + "‰";
                case 7: return (ru ? "Скорость  " : "Speed  ") + c.speed.get() + "x";
                case 8: return (ru ? "Заливка  " : "Fill  ") + Math.round(c.fillAlpha.get()*100) + "%";
                default: return (ru ? "Совместимость  " : "Compatibility  ") + yes(c.compatibilityMode.get());
            }
        }

        private void step(DoubleValue value, int delta, int min, int max) {
            long v = Math.round(value.get()*1000) + delta;
            value.set((v > max ? min : v)/1000.0);
        }

        private void change(int i, Button button) {
            try {
                switch (i) {
                    case 0: c.enabled.set(!c.enabled.get()); break;
                    case 1: c.preset.set(c.preset.get().next()); break;
                    case 2: c.maxDistance.set(Math.min(40, (c.maxDistance.get()/10 % 4+1)*10)); break;
                    case 3: c.showSelf.set(!c.showSelf.get()); break;
                    case 4:
                        ClientConfig.ColorMode[] modes = ClientConfig.ColorMode.values();
                        c.colorMode.set(modes[(c.colorMode.get().ordinal()+1)%modes.length]);
                        break;
                    case 5: step(c.brightness,250,250,2000); break;
                    case 6: step(c.thickness,5,5,40); break;
                    case 7: step(c.speed,250,0,2500); break;
                    case 8: step(c.fillAlpha,40,0,600); break;
                    default: c.compatibilityMode.set(!c.compatibilityMode.get());
                }
                button.setMessage(new StringTextComponent(text(i)));
                ClientBootstrap.save();
                error = null;
            } catch (RuntimeException ex) {
                if (error == null) LogManager.getLogger("NeonTrace").error("Saving settings", ex);
                error = ru ? "Не удалось сохранить настройки" : "Unable to save settings";
            }
        }

        @Override protected void init() {
            int w = Math.min(154, (width - 16)/2);
            top = Math.max(30, height/2 - 65);
            for (int i=0;i<10;i++) {
                final int index=i;
                int x = width/2 + ((i&1)==0 ? -w-3 : 3);
                addButton(new Button(x,top+23*(i/2),w,20,new StringTextComponent(text(i)),
                        b -> change(index,b)));
            }
            addButton(new Button(width/2-60,top+121,120,20,
                    new StringTextComponent(ru ? "Готово" : "Done"), b -> onClose()));
        }

        @Override public boolean isPauseScreen() { return false; }

        @Override public void render(MatrixStack stack, int mx, int my, float partial) {
            renderBackground(stack);
            drawCenteredString(stack,font,"NeonTrace",width/2,top-24,0x64F4FF);
            if (error != null) drawCenteredString(stack,font,error,width/2,top-12,0xFF9393);
            super.render(stack,mx,my,partial);
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Выбор опорного блока и отслеживание игроков
    // ──────────────────────────────────────────────────────────────────────────

    // 08 / 23  BlockTarget
    public static final class BlockTarget {
        public int x, y, z;
        public boolean valid, fluid;
        public double topY, gap, area, centerX, centerZ;

        // Мировые координаты. Перевод во float только после вычитания камеры.
        private final double[] boxes = new double[6 * 32];
        private int count;

        public void clear() {
            valid = fluid = false;
            count = 0;
            x = y = z = 0;
            topY = gap = area = centerX = centerZ = 0.0;
        }

        public boolean sameBlock(BlockTarget other) {
            return valid && other != null && other.valid
                    && x == other.x && y == other.y && z == other.z;
        }

        public void copyFrom(BlockTarget src) {
            if (src == this) return;
            if (src == null || !src.valid) {
                clear();
                return;
            }
            x = src.x;
            y = src.y;
            z = src.z;
            valid = true;
            fluid = src.fluid;
            topY = src.topY;
            gap = src.gap;
            area = src.area;
            centerX = src.centerX;
            centerZ = src.centerZ;
            count = src.count;
            System.arraycopy(src.boxes, 0, boxes, 0, count * 6);
        }

        void addBox(double x0, double y0, double z0,
                    double x1, double y1, double z1, boolean primary) {
            int i = count * 6;
            if (i == boxes.length) {
                if (!primary) return;
                i -= 6;
            } else {
                count++;
            }
            boxes[i] = x + x0;
            boxes[i + 1] = y + y0;
            boxes[i + 2] = z + z0;
            boxes[i + 3] = x + x1;
            boxes[i + 4] = y + y1;
            boxes[i + 5] = z + z1;
            if (primary) {
                centerX = x + (x0 + x1) * 0.5;
                centerZ = z + (z0 + z1) * 0.5;
            }
        }

        public int boxCount() { return count; }
        public double minX(int i) { return boxes[i * 6]; }
        public double minY(int i) { return boxes[i * 6 + 1]; }
        public double minZ(int i) { return boxes[i * 6 + 2]; }
        public double maxX(int i) { return boxes[i * 6 + 3]; }
        public double maxY(int i) { return boxes[i * 6 + 4]; }
        public double maxZ(int i) { return boxes[i * 6 + 5]; }

        public float heightAlpha() {
            return valid ? (float) (1.0 / (1.0 + gap * gap / 64.0)) : 0f;
        }
    }

    // 09 / 23  BlockFinder
    // Один экземпляр на клиентский поток. Вызов только на тике.
    public static final class BlockFinder {
        private static final double EPS = 1.0e-7;
        private final BlockPos.Mutable pos = new BlockPos.Mutable();
        private final BlockPos.Mutable above = new BlockPos.Mutable();
        private final BlockTarget cell = new BlockTarget();
        private final BlockTarget best = new BlockTarget();
        private final VoxelShapes.ILineConsumer consumer = this::box;
        private double left, right, front, back, feet, ceiling, floor;
        private double largest, snowOffset;

        public static boolean inRange(ClientWorld world, PlayerEntity self,
                                      PlayerEntity player, ClientConfig.Snapshot cfg) {
            return world != null && self != null && player != null && cfg != null
                    && self.level == world && player.level == world
                    && (self != player || cfg.showSelf)
                    && player.isAlive() && !player.isSpectator()
                    && cfg.inRange(self.distanceToSqr(player));
        }

        public boolean find(ClientWorld world, PlayerEntity self, PlayerEntity player,
                            ClientConfig.Snapshot cfg, BlockTarget out) {
            if (out == null) return false;
            if (!inRange(world, self, player, cfg)) {
                out.clear();
                return false;
            }

            Entity base = player.getRootVehicle();
            AxisAlignedBB body = player.getBoundingBox();
            AxisAlignedBB mount = base.getBoundingBox();
            feet = Math.min(body.minY, mount.minY);
            ceiling = mount.maxY;
            floor = feet - cfg.searchDepth;
            best.clear();

            int high = Math.min(world.getMaxBuildHeight() - 1, (int) Math.floor(feet + EPS));
            int low = Math.max(0, (int) Math.ceil(floor - 1.5 - EPS));
            if (high < low || !Double.isFinite(feet)) {
                out.clear();
                return false;
            }

            ISelectionContext context = ISelectionContext.of(base);
            int endX = (int) Math.ceil(body.maxX);
            int endZ = (int) Math.ceil(body.maxZ);
            for (int x = (int) Math.floor(body.minX); x < endX; x++) {
                for (int z = (int) Math.floor(body.minZ); z < endZ; z++) {
                    IChunk chunk = world.getChunk(x >> 4, z >> 4, ChunkStatus.FULL, false);
                    if (chunk == null) continue;
                    left = body.minX - x;
                    right = body.maxX - x;
                    front = body.minZ - z;
                    back = body.maxZ - z;

                    for (int y = high; y >= low; y--) {
                        // Забор может выступать на полблока выше своей ячейки.
                        if (best.valid && y + 1.5 < best.topY - EPS) break;
                        pos.set(x, y, z);
                        BlockState state = chunk.getBlockState(pos);
                        if (state.getBlock() == Blocks.AIR) continue;

                        cell.clear();
                        cell.x = x;
                        cell.y = y;
                        cell.z = z;
                        largest = 0.0;
                        snowOffset = state.getBlock() == Blocks.SNOW ? 0.125 : 0.0;
                        VoxelShape shape = snowOffset > 0.0
                                ? state.getShape(world, pos, context)
                                : state.getCollisionShape(world, pos, context);
                        shape.forAllBoxes(consumer);

                        if (!cell.valid) {
                            FluidState fluid = state.getFluidState();
                            if (fluid.isEmpty()) continue;
                            above.set(x, y + 1, z);
                            if (fluid.getType().isSame(chunk.getFluidState(above).getType())) {
                                continue;
                            }
                            double h = fluid.getHeight(chunk, pos);
                            if (h <= 0.0 || y + h > ceiling + EPS) continue;
                            cell.clear();
                            cell.x = x;
                            cell.y = y;
                            cell.z = z;
                            cell.fluid = true;
                            box(0, 0, 0, 1, h, 1);
                        }
                        if (cell.valid && better(out)) best.copyFrom(cell);
                    }
                }
            }
            out.copyFrom(best);
            return out.valid;
        }

        private void box(double x0, double y0, double z0,
                         double x1, double y1, double z1) {
            double top = cell.y + y1;
            double support = top - snowOffset;
            if ((!cell.fluid && support > feet + EPS) || support < floor - EPS) return;

            double dx = Math.min(right, x1) - Math.max(left, x0);
            double dz = Math.min(back, z1) - Math.max(front, z0);
            double area = dx > 0.0 && dz > 0.0 ? dx * dz : 0.0;
            boolean primary = false;
            if (area > 0.0 && (!cell.valid || top >= cell.topY - EPS)) {
                if (!cell.valid || top > cell.topY + EPS) {
                    cell.area = largest = 0.0;
                    cell.topY = top;
                    cell.gap = Math.max(0.0, feet - support);
                    cell.valid = true;
                }
                cell.area += area;
                if (area > largest) {
                    largest = area;
                    primary = true;
                }
            }
            cell.addBox(x0, y0, z0, x1, y1, z1, primary);
        }

        private boolean better(BlockTarget previous) {
            if (!best.valid) return true;
            double dy = cell.topY - best.topY;
            if (Math.abs(dy) > EPS) return dy > 0.0;
            double delta = cell.area - best.area;
            if (Math.abs(delta) > EPS) return delta > 0.0;
            return cell.sameBlock(previous) && !best.sameBlock(previous);
        }
    }

    // 10 / 23  TrailBuffer
    public static final class TrailBuffer {
        private static final int CAP = ClientConfig.TRAIL_CAPACITY;
        private static final int LIFE = 20;
        private final BlockTarget[] slots = new BlockTarget[CAP];
        private final long[] born = new long[CAP];
        private final BlockTarget last = new BlockTarget();
        private int head, size;
        private long lastTick;

        public TrailBuffer() {
            for (int i = 0; i < CAP; i++) slots[i] = new BlockTarget();
        }

        public void clear() {
            head = size = 0;
            last.clear();
        }

        public void tick(ClientWorld world, BlockTarget current, long now, int limit) {
            if (world == null || current == null || !current.valid || limit <= 0) {
                clear();
                return;
            }
            if (last.valid && (now < lastTick || now - lastTick > 1
                    || Math.abs(current.x - last.x) > 1
                    || Math.abs(current.z - last.z) > 1
                    || Math.abs(current.topY - last.topY) > 1.5)) {
                clear();
            }
            lastTick = now;

            if (last.valid && !last.sameBlock(current) && last.gap <= 0.5) {
                head = (head + CAP - 1) % CAP;
                slots[head].copyFrom(last);
                born[head] = now;
                size = Math.min(size + 1, CAP);
            }
            last.copyFrom(current);
            size = Math.min(size, limit);

            int kept = 0;
            for (int i = 0; i < size; i++) {
                int src = (head + i) % CAP;
                if (now - born[src] >= LIFE) break;
                BlockTarget t = slots[src];
                if (t.sameBlock(current)) continue;
                if (world.getChunk(t.x >> 4, t.z >> 4, ChunkStatus.FULL, false) == null) {
                    continue;
                }
                int dst = (head + kept++) % CAP;
                if (src != dst) {
                    slots[src] = slots[dst];
                    slots[dst] = t;
                    born[dst] = born[src];
                }
            }
            size = kept;
        }

        public int size() {
            return size;
        }

        public BlockTarget get(int index) {
            if (index < 0 || index >= size) throw new IndexOutOfBoundsException();
            return slots[(head + index) % CAP];
        }

        public float alpha(int index, long now, float partialTicks) {
            if (index < 0 || index >= size) return 0f;
            long age = now - born[(head + index) % CAP];
            if (age < 0 || age >= LIFE) return 0f;
            float remaining = 1f - (age + Math.max(0f, Math.min(1f, partialTicks))) / LIFE;
            return remaining * remaining;
        }
    }

    // 11 / 23  TrackedPlayer
    public static final class TrackedPlayer {
        public enum State { HIDDEN, FADE_IN, VISIBLE, FADE_OUT }

        public final BlockTarget target = new BlockTarget();
        public final TrailBuffer trail = new TrailBuffer();
        public State state = State.HIDDEN;
        public long appearedAt, generation;
        public boolean shatter, moving;
        public String label;

        UUID id;
        PlayerEntity owner;
        boolean selected;
        private int missing, vehicleId, meters, seconds;
        private double progress, previous, x, y, z, oldX, oldY, oldZ;

        void reset() {
            generation++;
            id = null;
            owner = null;
            state = State.HIDDEN;
            selected = shatter = moving = false;
            missing = 0;
            progress = previous = 0.0;
            label = null;
            target.clear();
            trail.clear();
        }

        boolean finished() {
            return state == State.FADE_OUT && progress == 0.0;
        }

        void update(ClientWorld world, PlayerEntity p, boolean invisible,
                    double distanceSq, long now, ClientConfig.Snapshot cfg) {
            boolean first = owner == null;
            if (first) {
                owner = p;
                id = p.getUUID();
                appearedAt = now;
            }
            int mount = p.getRootVehicle().getId();
            // Клиент не всегда отличает короткий телепорт от обычного шага.
            boolean jump = first || mount != vehicleId || p.distanceToSqr(x, y, z) > 2.25;
            if (jump) {
                generation++;
                trail.clear();
            }
            vehicleId = mount;
            oldX = jump ? p.getX() : x;
            oldY = jump ? p.getY() : y;
            oldZ = jump ? p.getZ() : z;
            x = p.getX();
            y = p.getY();
            z = p.getZ();
            moving = (x - oldX) * (x - oldX) + (z - oldZ) * (z - oldZ) > 0.0001;

            previous = progress;
            missing = invisible ? 0 : missing + 1;
            boolean fading = missing > cfg.graceTicks;
            shatter = fading && state != State.FADE_OUT;
            if (fading) {
                progress -= 1.0 / cfg.fadeOutTicks;
                if (progress < 1.0e-9) progress = 0.0;
                state = State.FADE_OUT;
            } else {
                progress += 1.0 / cfg.fadeInTicks;
                if (progress > 1.0 - 1.0e-9) progress = 1.0;
                state = progress == 1.0 ? State.VISIBLE : State.FADE_IN;
            }

            if (cfg.active(EffectPreset.Effect.TRAIL)) {
                trail.tick(world, target, now, cfg.trailLength);
            } else {
                trail.clear();
            }
            if (cfg.active(EffectPreset.Effect.LABEL) && p.getGameProfile() != null) updateLabel(p, distanceSq);
            else label = null;
        }

        private void updateLabel(PlayerEntity p, double distanceSq) {
            EffectInstance effect = p.getEffect(Effects.INVISIBILITY);
            int time = effect == null || effect.isNoCounter() || effect.getDuration() <= 0
                    ? -1 : 1 + (effect.getDuration() - 1) / 20;
            int distance = (int) Math.round(Math.sqrt(distanceSq));
            if (label != null && meters == distance && seconds == time) return;
            meters = distance;
            seconds = time;
            label = p.getGameProfile().getName() + "  " + meters + "m";
            if (time >= 0) {
                label += "  " + time / 60 + ":" + (time % 60 < 10 ? "0" : "") + time % 60;
            }
        }

        public boolean canRender(ClientWorld world, PlayerEntity self, ClientConfig.Snapshot cfg) {
            return target.valid && self != null && self.isAlive()
                    && BlockFinder.inRange(world, self, owner, cfg);
        }

        public float alpha(float partial) {
            return AnimationUtil.smooth((float) AnimationUtil.lerp(previous, progress, partial));
        }

        public float scale(float partial) {
            return 1f + 0.06f * (1f - alpha(partial));
        }

        public double x(float partial) { return AnimationUtil.lerp(oldX, x, partial); }
        public double y(float partial) { return AnimationUtil.lerp(oldY, y, partial); }
        public double z(float partial) { return AnimationUtil.lerp(oldZ, z, partial); }
    }

    // 12 / 23  InvisibleTracker
    public static final class InvisibleTracker {
        private static final int CAP = ClientConfig.PLAYER_CAPACITY;

        private static final class Candidate {
            final BlockTarget hit = new BlockTarget();
            PlayerEntity player;
            double distanceSq;
            boolean invisible;

            boolean before(boolean hidden, double d, UUID id) {
                if (invisible != hidden) return invisible;
                if (distanceSq != d) return distanceSq < d;
                return player.getUUID().compareTo(id) < 0;
            }
        }

        private final BlockFinder finder = new BlockFinder();
        private final Map<UUID, TrackedPlayer> cache = new HashMap<>(CAP * 2);
        private final TrackedPlayer[] pool = new TrackedPlayer[CAP];
        private final TrackedPlayer[] active = new TrackedPlayer[CAP];
        private final Candidate[] queue = new Candidate[CAP];
        private ClientWorld world;
        private PlayerEntity self;
        private long lastTick;
        private int size;

        public InvisibleTracker() {
            for (int i = 0; i < CAP; i++) {
                pool[i] = new TrackedPlayer();
                queue[i] = new Candidate();
            }
        }

        public int size() { return size; }

        public TrackedPlayer get(int index) {
            if (index < 0 || index >= size) throw new IndexOutOfBoundsException();
            return active[index];
        }

        public void clear() {
            for (int i = 0; i < CAP; i++) {
                pool[i].reset();
                queue[i].player = null;
                active[i] = null;
            }
            cache.clear();
            size = 0;
            world = null;
            self = null;
        }

        // true означает, что симуляция продвинулась ровно один раз.
        public boolean tick(ClientWorld level, PlayerEntity local,
                            ClientConfig.Snapshot cfg, boolean paused) {
            if (level == null || local == null || cfg == null || !cfg.enabled
                    || local.level != level || !local.isAlive()) {
                if (world != null) clear();
                return false;
            }

            long now = level.getGameTime();
            if (world != null && (world != level || self != local || now < lastTick)) clear();
            if (paused || (world != null && now == lastTick)) return false;
            world = level;
            self = local;
            lastTick = now;

            boolean complete = false;
            try {
                int count = collect(cfg);
                int kept = locate(count, cfg);
                commit(kept, now, cfg);
                complete = true;
                return true;
            } finally {
                for (int i = 0; i < CAP; i++) queue[i].player = null;
                if (!complete) clear();
            }
        }

        private int collect(ClientConfig.Snapshot cfg) {
            List<? extends PlayerEntity> players = world.players();
            int n = 0;
            for (int i = 0; i < players.size(); i++) {
                PlayerEntity p = players.get(i);
                if (!BlockFinder.inRange(world, self, p, cfg)) continue;
                UUID id = p.getUUID();
                if (id == null) continue;
                boolean hidden = p.isInvisible() || p.hasEffect(Effects.INVISIBILITY);
                TrackedPlayer old = cache.get(id);
                if (!hidden && (old == null || old.owner != p || old.finished())) continue;

                double d = self.distanceToSqr(p);
                int at = 0;
                while (at < n && queue[at].before(hidden, d, id)) at++;
                if (at == CAP) continue;
                int end = Math.min(n, CAP - 1);
                Candidate c = queue[end];
                System.arraycopy(queue, at, queue, at + 1, end - at);
                queue[at] = c;
                c.player = p;
                c.distanceSq = d;
                c.invisible = hidden;
                if (n < CAP) n++;
            }
            return n;
        }

        private int locate(int count, ClientConfig.Snapshot cfg) {
            int kept = 0;
            next:
            for (int i = 0; i < count && kept < cfg.maxPlayers; i++) {
                Candidate c = queue[i];
                UUID id = c.player.getUUID();
                for (int j = 0; j < kept; j++) {
                    if (id.equals(queue[j].player.getUUID())) continue next;
                }

                TrackedPlayer old = cache.get(id);
                boolean reuse = old != null && old.owner == c.player && !old.finished();
                c.hit.copyFrom(reuse ? old.target : null);
                if (!finder.find(world, self, c.player, cfg, c.hit)) continue;
                if (reuse) old.selected = true;
                queue[i] = queue[kept];
                queue[kept++] = c;
            }
            return kept;
        }

        private void commit(int kept, long now, ClientConfig.Snapshot cfg) {
            for (int i = 0; i < size; i++) {
                TrackedPlayer old = active[i];
                if (!old.selected) {
                    cache.remove(old.id);
                    old.reset();
                }
                old.selected = false;
                active[i] = null;
            }
            int free = 0;
            size = 0;
            for (int i = 0; i < kept; i++) {
                Candidate c = queue[i];
                UUID id = c.player.getUUID();
                TrackedPlayer t = cache.get(id);
                if (t == null) {
                    while (pool[free].owner != null) free++;
                    t = pool[free++];
                    cache.put(id, t);
                }
                t.target.copyFrom(c.hit);
                t.update(world, c.player, c.invisible, c.distanceSq, now, cfg);
                active[size++] = t;
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Время анимаций и цвет
    // ──────────────────────────────────────────────────────────────────────────

    // 13 / 23  AnimationUtil
    public static final class AnimationUtil {
        private AnimationUtil() {}

        public static float clamp01(float x) {
            return x > 0f ? Math.min(x, 1f) : 0f;
        }

        public static float smooth(float x) {
            float t = clamp01(x);
            return t * t * (3f - 2f * t);
        }

        public static double lerp(double from, double to, float partial) {
            return from + (to - from) * clamp01(partial);
        }

        // Скорость в единицах 0.0001. Общий и локальный множители дают максимум 25.
        public static double phase(long tick, float partial, int period, float speed) {
            if (period <= 0 || !(speed > 0f)) return 0.0;
            long rate = Math.round(Math.min(25f, speed) * 10000.0);
            long cycle = 10000L * period;
            long units = Math.floorMod((tick % cycle) * rate, cycle);
            double turns = (units + clamp01(partial) * (double) rate) / cycle;
            return turns - Math.floor(turns);
        }

        public static float pulse(long tick, float partial, int period, float speed) {
            double angle = phase(tick, partial, period, speed) * (2.0 * Math.PI);
            return (float) (0.5 - 0.5 * Math.cos(angle));
        }
    }

    // 14 / 23  ColorUtil
    public static final class ColorUtil {
        private static final int SIZE = 2048;
        private static final int[] RAINBOW = new int[SIZE];
        private static final float[] WAVE = new float[SIZE];

        static {
            for (int i = 0; i < SIZE; i++) {
                float t = (float) i / SIZE;
                RAINBOW[i] = MathHelper.hsvToRgb(t, 0.92f, 1f) & 0xFFFFFF;
                WAVE[i] = (float) (0.5 - 0.5 * Math.cos(t * Math.PI * 2.0));
            }
        }

        private ColorUtil() {}

        // Одна единица фазы соответствует полному цветовому циклу.
        public static int rgb(ClientConfig.Snapshot cfg, double phase) {
            int i = (int) ((phase - Math.floor(phase)) * SIZE) & (SIZE - 1);
            switch (cfg.colorMode) {
                case STATIC:
                    return cfg.primaryRgb;
                case PULSE:
                    return mix(0, cfg.primaryRgb, 0.35f + 0.65f * WAVE[i]);
                case GRADIENT:
                    return mix(cfg.primaryRgb, cfg.secondaryRgb, WAVE[i]);
                default:
                    return RAINBOW[i];
            }
        }

        public static int mix(int from, int to, float amount) {
            int t = Math.round(256f * AnimationUtil.clamp01(amount));
            int s = 256 - t;
            int rb = (from & 0xFF00FF) * s + (to & 0xFF00FF) * t;
            int g = (from & 0x00FF00) * s + (to & 0x00FF00) * t;
            return ((rb >>> 8) & 0xFF00FF) | ((g >>> 8) & 0x00FF00);
        }

        public static int argb(int rgb, float alpha) {
            int a = Math.round(255f * AnimationUtil.clamp01(alpha));
            return (a << 24) | (rgb & 0xFFFFFF);
        }

        public static int tint(ClientConfig.Snapshot cfg, int rgb, float alpha) {
            return argb(rgb, alpha * cfg.brightness);
        }

        public static int color(ClientConfig.Snapshot cfg, double phase, float alpha) {
            return tint(cfg, rgb(cfg, phase), alpha);
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Защита рендера, OpenGL и буферы геометрии
    // ──────────────────────────────────────────────────────────────────────────

    // 15 / 23  RenderGuard
    /** Один экземпляр на независимый проход. Время измеряется клиентскими тиками. */
    public static final class RenderGuard {
        private static final Logger LOG = LogManager.getLogger("NeonTrace");
        private final String name;
        private int failures, delay;
        private long retryAt;
        private boolean reported;

        public RenderGuard(String name) { this.name = name; }

        public boolean ready(long tick) {
            return tick >= retryAt;
        }

        public void success() {
            failures = delay = 0;
        }

        public boolean fail(long tick, Throwable error) {
            boolean first = !reported;
            if (first) {
                reported = true;
                LOG.error("NeonTrace / " + name, error);
            }
            if (++failures >= 3 || delay != 0) {
                delay = delay == 0 ? 100 : Math.min(delay * 2, 1600);
                retryAt = tick + delay;
                failures = 0;
            }
            return first;
        }

        public void reset() {
            failures = delay = 0;
            retryAt = 0;
            reported = false;
        }
    }

    // 16 / 23  GlStateGuard
    static final class GlStateGuard {
        private static final int MASK = GL_CURRENT_BIT | GL_COLOR_BUFFER_BIT
                | GL_DEPTH_BUFFER_BIT | GL_ENABLE_BIT | GL_TEXTURE_BIT
                | GL_TRANSFORM_BIT | GL_LIGHTING_BIT | GL_POLYGON_BIT;

        private final FloatBuffer matrix = ByteBuffer.allocateDirect(64)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();

        private GLCapabilities context;
        private int attribMax, clientMax, modelMax, units, coords;

        private boolean available(GLCapabilities caps) {
            if (!caps.OpenGL20 || caps.glPushAttrib == 0L) return false;
            if (context != caps) {
                attribMax = glGetInteger(GL_MAX_ATTRIB_STACK_DEPTH);
                clientMax = glGetInteger(GL_MAX_CLIENT_ATTRIB_STACK_DEPTH);
                modelMax = glGetInteger(GL_MAX_MODELVIEW_STACK_DEPTH);
                units = glGetInteger(GL13.GL_MAX_TEXTURE_UNITS);
                coords = glGetInteger(GL20.GL_MAX_TEXTURE_COORDS);
                context = caps;
            }
            return glGetInteger(GL20.GL_CURRENT_PROGRAM) == 0
                    && glGetInteger(GL_DEPTH_BITS) > 0
                    && glGetInteger(GL_ATTRIB_STACK_DEPTH) < attribMax
                    && glGetInteger(GL_CLIENT_ATTRIB_STACK_DEPTH) < clientMax
                    && glGetInteger(GL_MODELVIEW_STACK_DEPTH) < modelMax;
        }

        // Внутри области используются только прямые вызовы OpenGL.
        boolean draw(Matrix4f pose, GeometryBatch.Layer glow,
                     GeometryBatch.Layer alpha, boolean compatibility) {
            GLCapabilities caps = GL.getCapabilities();
            if (!available(caps)) return false;
            ((Buffer) matrix).clear();
            pose.store(matrix);
            ((Buffer) matrix).rewind();

            int vao = caps.OpenGL30 || caps.GL_ARB_vertex_array_object
                    ? glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING) : 0;
            if (vao != 0) GL30.glBindVertexArray(0);
            try {
                glPushAttrib(MASK);
                try {
                    glPushClientAttrib(GL_CLIENT_VERTEX_ARRAY_BIT);
                    try {
                        glMatrixMode(GL_MODELVIEW);
                        glPushMatrix();
                        try {
                            glMultMatrixf(matrix);
                            configure();
                            glow.draw(!compatibility);
                            alpha.draw(false);
                        } finally {
                            glPopMatrix();
                        }
                    } finally {
                        glPopClientAttrib();
                    }
                } finally {
                    glPopAttrib();
                }
            } finally {
                if (vao != 0) GL30.glBindVertexArray(vao);
            }
            return true;
        }

        private void configure() {
            glEnable(GL_DEPTH_TEST);
            glDepthFunc(GL_LEQUAL);
            glDepthMask(false);
            glEnable(GL_BLEND);
            GL14.glBlendEquation(GL14.GL_FUNC_ADD);
            glDisable(GL_ALPHA_TEST);
            glDisable(GL_CULL_FACE);
            glDisable(GL_LIGHTING);
            glDisable(GL_FOG);
            glDisable(GL_COLOR_LOGIC_OP);
            glDisable(GL_POLYGON_OFFSET_FILL);
            glPolygonMode(GL_FRONT_AND_BACK, GL_FILL);
            glShadeModel(GL_SMOOTH);

            for (int i = 0; i < units; i++) {
                GL13.glActiveTexture(GL13.GL_TEXTURE0 + i);
                glDisable(GL_TEXTURE_1D);
                glDisable(GL_TEXTURE_2D);
                glDisable(GL12.GL_TEXTURE_3D);
                glDisable(GL13.GL_TEXTURE_CUBE_MAP);
            }
            for (int i = 0; i < coords; i++) {
                GL13.glClientActiveTexture(GL13.GL_TEXTURE0 + i);
                glDisableClientState(GL_TEXTURE_COORD_ARRAY);
            }

            GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
            glDisableClientState(GL_NORMAL_ARRAY);
            glDisableClientState(GL_INDEX_ARRAY);
            glDisableClientState(GL_EDGE_FLAG_ARRAY);
            glDisableClientState(GL14.GL_SECONDARY_COLOR_ARRAY);
            glDisableClientState(GL14.GL_FOG_COORDINATE_ARRAY);
            glEnableClientState(GL_VERTEX_ARRAY);
            glEnableClientState(GL_COLOR_ARRAY);
        }
    }

    // 17 / 23  GeometryBatch
    public static final class GeometryBatch {
        private static final int STRIDE = 16;
        private static final int QUAD = 4 * STRIDE;
        private final GlStateGuard guard = new GlStateGuard();
        public final Layer glow = new Layer(65536);
        public final Layer alpha = new Layer(32768);
        private double cameraX, cameraY, cameraZ;

        // Все координаты на входе мировые, в double.
        public void reset(double x, double y, double z) {
            discard();
            cameraX = x;
            cameraY = y;
            cameraZ = z;
        }

        public void discard() {
            glow.used = 0;
            alpha.used = 0;
        }

        public boolean flush(Matrix4f pose, boolean compatibility) {
            try {
                if (pose == null || (glow.used == 0 && alpha.used == 0)) return false;
                return guard.draw(pose, glow, alpha, compatibility);
            } finally {
                discard();
            }
        }

        public final class Layer {
            private final ByteBuffer data, colors;
            private int used;

            private Layer(int capacity) {
                data = ByteBuffer.allocateDirect(capacity * QUAD).order(ByteOrder.nativeOrder());
                colors = data.duplicate();
                ((Buffer) colors).position(12);
            }

            public int remaining() {
                return (data.capacity() - used) / QUAD;
            }

            public boolean quad(double ax, double ay, double az, int a,
                                double bx, double by, double bz, int b,
                                double cx, double cy, double cz, int c,
                                double dx, double dy, double dz, int d) {
                if (remaining() == 0 || ((a | b | c | d) >>> 24) == 0) return false;
                if (!vertex(used, ax, ay, az, a)
                        || !vertex(used + STRIDE, bx, by, bz, b)
                        || !vertex(used + 2 * STRIDE, cx, cy, cz, c)
                        || !vertex(used + 3 * STRIDE, dx, dy, dz, d)) return false;
                used += QUAD;
                return true;
            }

            // Полоса вдоль ребра, развёрнутая к камере. Ширина в блоках.
            public boolean ribbon(double ax, double ay, double az,
                                  double bx, double by, double bz,
                                  double width, int start, int end) {
                if (!(width > 0.0) || remaining() == 0) return false;
                double x = bx - ax, y = by - ay, z = bz - az;
                double u = cameraX - ax, v = cameraY - ay, w = cameraZ - az;
                double nx = y * w - z * v;
                double ny = z * u - x * w;
                double nz = x * v - y * u;
                double n2 = nx * nx + ny * ny + nz * nz;
                if (!(n2 > 1.0e-20)) return false;
                double k = 0.5 * width / Math.sqrt(n2);
                nx *= k;
                ny *= k;
                nz *= k;
                return quad(ax - nx, ay - ny, az - nz, start,
                            bx - nx, by - ny, bz - nz, end,
                            bx + nx, by + ny, bz + nz, end,
                            ax + nx, ay + ny, az + nz, start);
            }

            private boolean vertex(int p, double x, double y, double z, int argb) {
                float rx = (float) (x - cameraX);
                float ry = (float) (y - cameraY);
                float rz = (float) (z - cameraZ);
                if (!Float.isFinite(rx) || !Float.isFinite(ry) || !Float.isFinite(rz)) {
                    return false;
                }
                data.putFloat(p, rx);
                data.putFloat(p + 4, ry);
                data.putFloat(p + 8, rz);
                data.put(p + 12, (byte) (argb >>> 16));
                data.put(p + 13, (byte) (argb >>> 8));
                data.put(p + 14, (byte) argb);
                data.put(p + 15, (byte) (argb >>> 24));
                return true;
            }

            void draw(boolean additive) {
                if (used == 0) return;
                GL14.glBlendFuncSeparate(GL_SRC_ALPHA, additive ? GL_ONE : GL_ONE_MINUS_SRC_ALPHA,
                        GL_ZERO, GL_ONE);
                glVertexPointer(3, GL_FLOAT, STRIDE, data);
                glColorPointer(4, GL_UNSIGNED_BYTE, STRIDE, colors);
                glDrawArrays(GL_QUADS, 0, used / STRIDE);
            }
        }
    }

    // 18 / 23  RenderFrame
    /** Рабочая память одного потока рендера. Не хранит мир или сущности. */
    public static final class RenderFrame {
        public static final double TAU = 2.0 * Math.PI;
        public final GeometryBatch batch = new GeometryBatch();
        public ClientConfig.Snapshot cfg;
        public float partial;
        public long tick;
        private double x, y, z;
        private double rx, ry, rz, ux, uy, uz;
        private final FloatBuffer view = buffer(), projection = buffer();
        private final double[] clip = new double[16], planes = new double[24];
        private final double[] phases = new double[EffectPreset.Effect.values().length];
        private static final EffectPreset.Effect[] EFFECTS = EffectPreset.Effect.values();

        private static FloatBuffer buffer() {
            return ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer();
        }

        public void prepare(ClientConfig.Snapshot settings, long now, float pt,
                            Vector3d camera, Matrix4f pose, Matrix4f proj) {
            cfg = settings;
            tick = now;
            partial = AnimationUtil.clamp01(pt);
            x = camera.x;
            y = camera.y;
            z = camera.z;
            batch.reset(x, y, z);
            for (EffectPreset.Effect e : EFFECTS) phases[e.ordinal()] = phase(e, 100);
            ((Buffer) view).clear();
            ((Buffer) projection).clear();
            pose.store(view);
            proj.store(projection);

            // Первые две строки матрицы вида задают оси экранной плоскости.
            rx = view.get(0); ry = view.get(4); rz = view.get(8);
            ux = view.get(1); uy = view.get(5); uz = view.get(9);
            for (int col = 0; col < 16; col += 4) {
                for (int r = 0; r < 4; r++) {
                    double sum = 0;
                    for (int k = 0; k < 4; k++) {
                        sum += (double) projection.get(4 * k + r) * view.get(col + k);
                    }
                    clip[col + r] = sum;
                }
            }
            for (int i = 0; i < 6; i++) {
                int row = i / 2, sign = (i & 1) == 0 ? 1 : -1;
                int off = 4 * i;
                for (int j = 0; j < 4; j++) {
                    planes[off + j] = clip[4 * j + 3] + sign * clip[4 * j + row];
                }
                double a = planes[off], b = planes[off + 1], c = planes[off + 2];
                double n = Math.sqrt(a * a + b * b + c * c);
                if (n > 1e-12) {
                    for (int j = 0; j < 4; j++) planes[off + j] /= n;
                } else {
                    for (int j = 0; j < 4; j++) planes[off + j] = 0;
                }
            }
        }

        public boolean visible(double px, double py, double pz, double r) {
            double a = px - x, b = py - y, c = pz - z;
            for (int i = 0; i < 24; i += 4) {
                if (planes[i] * a + planes[i + 1] * b
                        + planes[i + 2] * c + planes[i + 3] < -r) return false;
            }
            return true;
        }

        public double distance(double px, double py, double pz) {
            double a = px - x, b = py - y, c = pz - z;
            return Math.sqrt(a * a + b * b + c * c);
        }

        // Единица экранного размера равна 1/360 высоты кадра. Учитываем FOV и зум.
        public double screenUnit(double px, double py, double pz) {
            double w = clip[3]*(px-x) + clip[7]*(py-y) + clip[11]*(pz-z) + clip[15];
            double focal = Math.abs(projection.get(5));
            return Math.min(.18, Math.abs(w) / (180.0 * Math.max(.1, focal)));
        }

        public double upX() { return ux; }
        public double upY() { return uy; }
        public double upZ() { return uz; }

        public double phase(EffectPreset.Effect e, int period) {
            return AnimationUtil.phase(tick, partial, period, cfg.speed(e));
        }

        public int color(EffectPreset.Effect e, double offset, float opacity) {
            return ColorUtil.color(cfg, phases[e.ordinal()] + offset, opacity * cfg.intensity(e));
        }

        public int rgb(EffectPreset.Effect e, double offset) {
            return ColorUtil.rgb(cfg, phases[e.ordinal()] + offset);
        }

        // Прямоугольник в плоскости камеры. Положительный Y направлен вверх.
        public void rect(GeometryBatch.Layer layer, double a, double b, double c,
                         double l, double low, double r, double high, int color) {
            layer.quad(a + rx*l + ux*low, b + ry*l + uy*low, c + rz*l + uz*low, color,
                       a + rx*r + ux*low, b + ry*r + uy*low, c + rz*r + uz*low, color,
                       a + rx*r + ux*high, b + ry*r + uy*high, c + rz*r + uz*high, color,
                       a + rx*l + ux*high, b + ry*l + uy*high, c + rz*l + uz*high, color);
        }

        public void sprite(double a, double b, double c, double w, double h, double angle, int col) {
            double co = Math.cos(angle), si = Math.sin(angle);
            double dx = (rx*co + ux*si)*w, dy = (ry*co + uy*si)*w, dz = (rz*co + uz*si)*w;
            double ex = (ux*co - rx*si)*h, ey = (uy*co - ry*si)*h, ez = (uz*co - rz*si)*h;
            batch.glow.quad(a-dx-ex, b-dy-ey, c-dz-ez, col, a+dx-ex, b+dy-ey, c+dz-ez, col,
                            a+dx+ex, b+dy+ey, c+dz+ez, col, a-dx+ex, b-dy+ey, c-dz+ez, col);
        }

        public void ringSprite(double a, double b, double c, double radius, int col) {
            double dx=rx, dy=ry, dz=rz, ex=ux, ey=uy, ez=uz;
            double inner=radius*.72;
            for (int i=0;i<8;i++) {
                double nx=(dx+ex)*.7071067811865476, ny=(dy+ey)*.7071067811865476;
                double nz=(dz+ez)*.7071067811865476;
                batch.glow.quad(a+inner*dx,b+inner*dy,c+inner*dz,col,
                        a+radius*dx,b+radius*dy,c+radius*dz,col,
                        a+radius*nx,b+radius*ny,c+radius*nz,col,
                        a+inner*nx,b+inner*ny,c+inner*nz,col);
                ex=(ex-dx)*.7071067811865476;
                ey=(ey-dy)*.7071067811865476;
                ez=(ez-dz)*.7071067811865476;
                dx=nx; dy=ny; dz=nz;
            }
        }

        public void orb(double a, double b, double c, double radius, int col) {
            int clear = col & 0xFFFFFF;
            double hx = rx * radius, hy = ry * radius, hz = rz * radius;
            double vx = ux * radius, vy = uy * radius, vz = uz * radius;
            for (int i = 0; i < 4; i++) {
                // Два треугольника с общим центром дают радиальный градиент
                // независимо от выбранной драйвером диагонали GL_QUADS.
                double mx=a+(hx+vx)*.70710678, my=b+(hy+vy)*.70710678, mz=c+(hz+vz)*.70710678;
                batch.glow.quad(a,b,c,col, a+hx,b+hy,c+hz,clear,
                        mx,my,mz,clear, a,b,c,col);
                batch.glow.quad(a,b,c,col, mx,my,mz,clear,
                        a+vx,b+vy,c+vz,clear, a,b,c,col);
                double t = hx; hx = vx; vx = -t;
                t = hy; hy = vy; vy = -t;
                t = hz; hz = vz; vz = -t;
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Контур, дополнительные эффекты и метки
    // ──────────────────────────────────────────────────────────────────────────

    // 19 / 23  NeonRenderer
    public static final class NeonRenderer {
        // Обход обеих граней по кругу и четыре вертикальных ребра.
        private static final int[] EDGES = {
                0,1, 1,5, 5,4, 4,0, 2,3, 3,7, 7,6, 6,2, 0,2, 1,3, 5,7, 4,6
        };
        private final double[] x = new double[8], y = new double[8], z = new double[8];
        private final int[] rgb = new int[8];

        public void draw(RenderFrame f, TrackedPlayer player) {
            BlockTarget t = player.target;
            ClientConfig.Snapshot cfg = f.cfg;
            if (!t.valid || !f.visible(t.x+.5, t.y+.7, t.z+.5, 1.6)) return;
            double distance = f.distance(t.centerX, t.topY, t.centerZ);
            double pulse = .5 - .5 * Math.cos(RenderFrame.TAU * f.phase(EffectPreset.Effect.BREATH, 52));
            double breath = pulse * cfg.intensity(EffectPreset.Effect.BREATH);
            double hover = cfg.intensity(EffectPreset.Effect.HOVER) * .007 *
                    (1 + Math.sin(RenderFrame.TAU * f.phase(EffectPreset.Effect.HOVER, 76)));
            double scale = player.scale(f.partial) + .008 * breath;
            double unit = f.screenUnit(t.centerX, t.topY, t.centerZ);
            double width = Math.max(cfg.thickness, Math.min(.11, .62 * unit));
            float opacity = player.alpha(f.partial) * t.heightAlpha()
                    * (float) (1 + .14 * breath);
            if (!(opacity > 0)) return;

            for (int i = 0; i < t.boxCount(); i++) {
                double minX = t.minX(i), minY = t.minY(i), minZ = t.minZ(i);
                double maxX = t.maxX(i), maxY = t.maxY(i), maxZ = t.maxZ(i);
                double padX = .002 + .5 * (scale - 1) * (maxX - minX);
                double padZ = .002 + .5 * (scale - 1) * (maxZ - minZ);
                for (int k = 0; k < 8; k++) {
                    x[k] = (k & 1) == 0 ? minX - padX : maxX + padX;
                    y[k] = ((k & 2) == 0 ? minY - .002 : maxY + .003) + hover;
                    z[k] = (k & 4) == 0 ? minZ - padZ : maxZ + padZ;
                    double hue = (x[k]-t.x)*.26 + (z[k]-t.z)*.31 + (y[k]-t.y)*.19;
                    rgb[k] = f.rgb(EffectPreset.Effect.OUTLINE, hue);
                }
                if (Math.abs(maxY - t.topY) < 1e-6) {
                    face(f, minX, minZ, maxX, maxZ, maxY + .002, opacity);
                }
                for (int j = 0; j < 12; j++) {
                    int a = EDGES[j*2], b = EDGES[j*2+1];
                    if (cfg.active(EffectPreset.Effect.OUTLINE)) tube(f, a, b, width, opacity, distance);
                    if (cfg.active(EffectPreset.Effect.CHASERS)) {
                        double pos = f.phase(EffectPreset.Effect.CHASERS, 38) * 4 - (j & 3) + (j / 4) * .45;
                        pos -= 4 * Math.floor(pos / 4);
                        if (pos < 1.36) chase(f, a, b, width, opacity, pos);
                    }
                }
            }
        }

        private void face(RenderFrame f, double x0, double z0, double x1, double z1,
                          double h, float a) {
            if (f.cfg.active(EffectPreset.Effect.FILL)) {
                float alpha = f.cfg.fillAlpha * a;
                f.batch.alpha.quad(
                        x0,h,z0,f.color(EffectPreset.Effect.FILL,0,alpha),
                        x1,h,z0,f.color(EffectPreset.Effect.FILL,.24,alpha),
                        x1,h,z1,f.color(EffectPreset.Effect.FILL,.51,alpha),
                        x0,h,z1,f.color(EffectPreset.Effect.FILL,.27,alpha));
            }
            if (f.cfg.active(EffectPreset.Effect.SCAN)) {
                double p = f.phase(EffectPreset.Effect.SCAN, 32);
                double line = z0 + (z1 - z0) * p;
                int col = f.color(EffectPreset.Effect.SCAN, p, a * (float) Math.sin(Math.PI * p));
                double back = Math.max(z0, line - .13);
                int fade = col & 0xFFFFFF;
                f.batch.glow.quad(x0,h,back,fade, x1,h,back,fade, x1,h,line,col, x0,h,line,col);
                f.batch.alpha.ribbon(x0,h+.002,line, x1,h+.002,line, .013, col, col);
            }
        }

        private void tube(RenderFrame f, int a, int b, double w, float opacity, double distance) {
            ClientConfig.Snapshot c = f.cfg;
            int cr = rgb[a], end = rgb[b];
            float alpha = opacity * c.intensity(EffectPreset.Effect.OUTLINE);
            float glow = alpha * c.intensity(EffectPreset.Effect.GLOW);
            int layers = distance > 26 ? Math.min(3, c.layers) : c.layers;
            if (layers == 1) {
                line(f, false, a,b,w*1.25,cr,end,alpha);
                return;
            }
            if (layers == 6) line(f,true,a,b,w*6.5,cr,end,.08f*glow);
            line(f,true,a,b,w*3.6,cr,end,.23f*glow);
            line(f,false,a,b,w*2.05,ColorUtil.mix(cr,0,.62f),ColorUtil.mix(end,0,.62f),.83f*alpha);
            line(f,false,a,b,w*1.5,cr,end,alpha);
            if (layers == 6) {
                line(f,false,a,b,w*.88,ColorUtil.mix(cr,0xFFFFFF,.52f),
                        ColorUtil.mix(end,0xFFFFFF,.52f),.93f*alpha);
                line(f,false,a,b,w*.41,0xFFFFFF,0xFFFFFF,.97f*alpha);
            }
        }

        private void line(RenderFrame f, boolean glow, int a, int b, double w, int c, int d, float opacity) {
            GeometryBatch.Layer layer = glow ? f.batch.glow : f.batch.alpha;
            // Рёбра параллельны осям. Небольшой нахлёст закрывает угловые просветы.
            double dx = Math.signum(x[b]-x[a]) * w * .28;
            double dy = Math.signum(y[b]-y[a]) * w * .28;
            double dz = Math.signum(z[b]-z[a]) * w * .28;
            layer.ribbon(x[a]-dx,y[a]-dy,z[a]-dz,x[b]+dx,y[b]+dy,z[b]+dz,w,
                    ColorUtil.tint(f.cfg,c,opacity),ColorUtil.tint(f.cfg,d,opacity));
        }

        private void chase(RenderFrame f, int a, int b, double width, float alpha, double pos) {
            double lo = Math.max(0, pos - .36), hi = Math.min(pos, 1);
            double dx = x[b]-x[a], dy = y[b]-y[a], dz = z[b]-z[a];
            int head = f.color(EffectPreset.Effect.CHASERS, .18*a, alpha * (float) ((hi-pos+.36)/.36));
            int tail = f.color(EffectPreset.Effect.CHASERS, .18*a, alpha * (float) ((lo-pos+.36)/.36));
            f.batch.glow.ribbon(x[a]+dx*lo,y[a]+dy*lo,z[a]+dz*lo,
                    x[a]+dx*hi,y[a]+dy*hi,z[a]+dz*hi,width*4,tail,head);
        }
    }

    // 20 / 23  EffectRenderer
    public static final class EffectRenderer {
        private static final double[] SIN = new double[1024];
        static {
            for (int i = 0; i < SIN.length; i++) SIN[i] = Math.sin(RenderFrame.TAU * i / SIN.length);
        }

        public void draw(RenderFrame f, TrackedPlayer p) {
            float opacity = p.alpha(f.partial);
            BlockTarget t = p.target;
            double x = p.x(f.partial), z = p.z(f.partial), h = t.topY + .018;
            float a = opacity * t.heightAlpha();
            if (f.cfg.active(EffectPreset.Effect.TRAIL)) trail(f, p, opacity);
            int sides = f.cfg.compatibilityMode || f.distance(x,h,z) > 20 ? 16 : 40;
            if (f.visible(x,h,z,2)) {
                double age = Math.max(0, f.tick - p.appearedAt + (double) f.partial);
                if (f.cfg.active(EffectPreset.Effect.FLASH)) {
                    double u = age * Math.max(.1, f.cfg.speed(EffectPreset.Effect.FLASH)) / 6;
                    if (u < 1) {
                        int col = f.color(EffectPreset.Effect.FLASH, .1, (float) (t.heightAlpha()*(1-u)));
                        f.orb(x,h+.08,z,.32+.54*u,col);
                        f.sprite(x,h+.08,z,.67,.028,0,col);
                        f.sprite(x,h+.08,z,.025,.52,0,col);
                    }
                }
                if (f.cfg.active(EffectPreset.Effect.SHOCKWAVE)) {
                    double u = age * Math.max(.1, f.cfg.speed(EffectPreset.Effect.SHOCKWAVE)) / 14;
                    if (u < 1) circle(f,EffectPreset.Effect.SHOCKWAVE,x,h,z,.1+1.42*u,.056-.039*u,
                            u,(float)((1-u)*t.heightAlpha()),sides,false);
                }
                if (f.cfg.active(EffectPreset.Effect.RINGS)) {
                    int count = sides == 16 ? 2 : 3;
                    for (int i = 0; i < count; i++) {
                        double turn = f.phase(EffectPreset.Effect.RINGS, 54+19*i) * (i == 1 ? -1 : 1);
                        circle(f,EffectPreset.Effect.RINGS,x,h+.005*i,z,.33+.106*i,.018,turn,a*.8f,sides,true);
                    }
                }
                if (f.cfg.active(EffectPreset.Effect.RIPPLES)) {
                    double u = f.phase(EffectPreset.Effect.RIPPLES, 35);
                    wave(f,x,h,z,u,a,sides);
                    if (p.moving) wave(f,x,h,z,(u+.5)%1,a*.85f,sides);
                }
                if (f.cfg.active(EffectPreset.Effect.ORBS)) {
                    for (int i = 0; i < 3; i++) {
                        double phase = f.phase(EffectPreset.Effect.ORBS,72)+i/3.0;
                        double ox = x+.52*Math.cos(RenderFrame.TAU*phase), oz = z+.52*Math.sin(RenderFrame.TAU*phase);
                        double oy = h+.24+.12*Math.sin(RenderFrame.TAU*(2*phase+i*.2));
                        f.orb(ox,oy,oz,.145,f.color(EffectPreset.Effect.ORBS,phase,a));
                        f.orb(ox,oy,oz,.056,ColorUtil.tint(f.cfg,0xFFFFFF,a*f.cfg.intensity(EffectPreset.Effect.ORBS)));
                    }
                }
            }
            if (f.cfg.active(EffectPreset.Effect.BEAM) && f.visible(x,h+1.9,z,2.1)) {
                int base = f.color(EffectPreset.Effect.BEAM,0,a*.65f);
                int tip = f.color(EffectPreset.Effect.BEAM,.4,0);
                f.batch.glow.ribbon(x,h,z,x,h+3.8,z,.043,base,tip);
                f.batch.glow.ribbon(x,h,z,x,h+3.8,z,.15,f.color(EffectPreset.Effect.BEAM,0,a*.12f),tip);
            }
            double py = p.y(f.partial);
            if (f.cfg.active(EffectPreset.Effect.HELIX) && f.visible(x,py+.9,z,1.5)) {
                int dots = sides == 16 ? 10 : 26;
                for (int i=0;i<dots;i++) {
                    double q = (i + f.phase(EffectPreset.Effect.HELIX, 8)) / dots;
                    double turn = RenderFrame.TAU * (q*1.8 + f.phase(EffectPreset.Effect.HELIX, 64));
                    int col = f.color(EffectPreset.Effect.HELIX, q, opacity * (float)Math.sin(Math.PI*q));
                    f.orb(x+.42*Math.cos(turn),py+1.93*q,z+.42*Math.sin(turn),.066,col);
                }
            }
        }

        private void wave(RenderFrame f, double x, double h, double z, double u, float a, int sides) {
            circle(f,EffectPreset.Effect.RIPPLES,x,h,z,.09+1.12*u,.031-.014*u,u,
                    a*(float)((1-u)*(1-u)),sides,false);
        }

        private void circle(RenderFrame f, EffectPreset.Effect effect, double x, double y, double z,
                            double radius, double width, double turn, float a, int n, boolean split) {
            int origin = (int) Math.round(turn*1024);
            double px = x + radius * SIN[(origin+256)&1023], pz = z + radius * SIN[origin&1023];
            int last = f.color(effect,turn,a);
            for (int i=1;i<=n;i++) {
                int u = origin + (i*1024)/n;
                double nx = x+radius*SIN[(u+256)&1023], nz = z+radius*SIN[u&1023];
                int next = f.color(effect,turn+i/(double)n,a);
                if (!split || (i % (n/2)) != 0) {
                    f.batch.alpha.ribbon(px,y,pz,nx,y,nz,width,last,next);
                    if (n > 16 && f.cfg.active(EffectPreset.Effect.GLOW)) {
                        int halo = f.color(effect,turn+i/(double)n,.22f*a*f.cfg.intensity(EffectPreset.Effect.GLOW));
                        f.batch.glow.ribbon(px,y,pz,nx,y,nz,3*width,halo,halo);
                    }
                }
                px = nx; pz = nz; last = next;
            }
        }

        private void trail(RenderFrame f, TrackedPlayer p, float opacity) {
            for (int i=0;i<p.trail.size();i++) {
                BlockTarget old = p.trail.get(i);
                if (!f.visible(old.centerX, old.topY, old.centerZ, 1.6)) continue;
                float a = opacity * p.trail.alpha(i,f.tick,f.partial);
                int col = f.color(EffectPreset.Effect.TRAIL, i*.075, a*.68f);
                for (int b=0;b<old.boxCount();b++) {
                    if (Math.abs(old.maxY(b)-old.topY)>1e-6) continue;
                    double l=old.minX(b), r=old.maxX(b), lo=old.minZ(b), hi=old.maxZ(b);
                    double h=old.topY+.005;
                    int tint = f.color(EffectPreset.Effect.TRAIL,i*.075,a*.12f);
                    f.batch.alpha.quad(l,h,lo,tint, r,h,lo,tint, r,h,hi,tint, l,h,hi,tint);
                    f.batch.glow.ribbon(l,h,lo,r,h,lo,.032,col,col);
                    f.batch.glow.ribbon(r,h,lo,r,h,hi,.032,col,col);
                    f.batch.glow.ribbon(r,h,hi,l,h,hi,.032,col,col);
                    f.batch.glow.ribbon(l,h,hi,l,h,lo,.032,col,col);
                }
            }
        }
    }

    // 21 / 23  LabelRenderer
    /** Шрифт 5x7 для никнеймов и таймера. Геометрия попадает в общий альфа-проход. */
    public static final class LabelRenderer {
        private static final long[] GLYPH = new long[128];
        private static void put(char c, int a, int b, int d, int e, int f, int g, int h) {
            GLYPH[c] = ((long)a<<30) | ((long)b<<25) | (d<<20) | (e<<15) | (f<<10) | (g<<5) | h;
        }
        static {
            put('0',14,17,19,21,25,17,14); put('1',4,12,4,4,4,4,14);
            put('2',14,17,1,2,4,8,31); put('3',30,1,1,14,1,1,30);
            put('4',2,6,10,18,31,2,2); put('5',31,16,16,30,1,1,30);
            put('6',14,16,16,30,17,17,14); put('7',31,1,2,4,8,8,8);
            put('8',14,17,17,14,17,17,14); put('9',14,17,17,15,1,1,14);
            put('A',14,17,17,31,17,17,17); put('B',30,17,17,30,17,17,30);
            put('C',15,16,16,16,16,16,15); put('D',30,17,17,17,17,17,30);
            put('E',31,16,16,30,16,16,31); put('F',31,16,16,30,16,16,16);
            put('G',14,17,16,23,17,17,15); put('H',17,17,17,31,17,17,17);
            put('I',14,4,4,4,4,4,14); put('J',7,2,2,2,2,18,12);
            put('K',17,18,20,24,20,18,17); put('L',16,16,16,16,16,16,31);
            put('M',17,27,21,21,17,17,17); put('N',17,25,25,21,19,19,17);
            put('O',14,17,17,17,17,17,14); put('P',30,17,17,30,16,16,16);
            put('Q',14,17,17,17,21,18,13); put('R',30,17,17,30,20,18,17);
            put('S',15,16,16,14,1,1,30); put('T',31,4,4,4,4,4,4);
            put('U',17,17,17,17,17,17,14); put('V',17,17,17,17,17,10,4);
            put('W',17,17,17,21,21,21,10); put('X',17,17,10,4,10,17,17);
            put('Y',17,17,10,4,4,4,4); put('Z',31,1,2,4,8,16,31);
            put('a',0,0,14,1,15,17,15); put('b',16,16,30,17,17,17,30);
            put('c',0,0,15,16,16,16,15); put('d',1,1,15,17,17,17,15);
            put('e',0,0,14,17,31,16,15); put('f',6,9,8,28,8,8,8);
            put('g',0,15,17,17,15,1,14); put('h',16,16,30,17,17,17,17);
            put('i',4,0,12,4,4,4,14); put('j',2,0,6,2,2,18,12);
            put('k',16,16,18,20,24,20,18); put('l',12,4,4,4,4,4,14);
            put('m',0,0,26,21,21,21,21); put('n',0,0,30,17,17,17,17);
            put('o',0,0,14,17,17,17,14); put('p',0,30,17,17,30,16,16);
            put('q',0,15,17,17,15,1,1); put('r',0,0,22,25,16,16,16);
            put('s',0,0,15,16,14,1,30); put('t',8,8,28,8,8,9,6);
            put('u',0,0,17,17,17,19,13); put('v',0,0,17,17,17,10,4);
            put('w',0,0,17,17,21,21,10); put('x',0,0,17,10,4,10,17);
            put('y',0,17,17,17,15,1,14); put('z',0,0,31,2,4,8,31);
            put('_',0,0,0,0,0,0,31); put(':',0,0,4,0,0,4,0);
            put('?',14,17,1,2,4,0,4); put('-',0,0,0,14,0,0,0);
        }

        public void draw(RenderFrame f, TrackedPlayer p, int row) {
            String text = p.label;
            if (text == null || text.isEmpty()) return;
            int n = Math.min(40, text.length());
            GeometryBatch.Layer layer = f.batch.alpha;
            if (layer.remaining() < 2 + 42*n) return;
            double x=p.x(f.partial), z=p.z(f.partial), y=p.target.topY+.72;
            double step = Math.max(.001, f.screenUnit(x,y,z));
            // Смещение в плоскости экрана сохраняет разрыв строк и при взгляде сверху.
            double offset = row * step * 14 + Math.max(0, 9*step - .48);
            x += offset * f.upX();
            y += offset * f.upY();
            z += offset * f.upZ();
            double half = (n*3-.5)*step;
            if (!f.visible(x,y,z,half+6*step)) return;
            float alpha = p.alpha(f.partial)*p.target.heightAlpha()*f.cfg.intensity(EffectPreset.Effect.LABEL);
            if (alpha < .015f) return;
            double edge = half + 3*step;
            f.rect(layer,x,y,z,-edge,-6*step,edge,6*step,ColorUtil.tint(f.cfg,0x07091A,.84f*alpha));
            f.rect(layer,x,y,z,-edge,-6*step,edge,-5*step,
                    ColorUtil.tint(f.cfg,f.rgb(EffectPreset.Effect.LABEL,0),alpha));
            for (int pass=0;pass<2;pass++) {
                int col=ColorUtil.tint(f.cfg,pass==0?0x000000:0xFFFFFF,alpha);
                double pad = pass == 0 ? .30 : .01;
                for (int i=0;i<n;i++) {
                    char ch=text.charAt(i);
                    if (ch==' ') continue;
                    long glyph=ch<GLYPH.length && GLYPH[ch]!=0 ? GLYPH[ch] : GLYPH['?'];
                    for (int r=0;r<7;r++) {
                        int bits=(int)(glyph >>> (30-5*r)) & 31;
                        for (int k=0;k<5;) {
                            if ((bits & (16>>k))==0) { k++; continue; }
                            int first=k++;
                            while (k<5 && (bits & (16>>k))!=0) k++;
                            f.rect(layer,x,y,z,(6*i+first-pad)*step-half,(2.5-r-pad)*step,
                                    (6*i+k+pad)*step-half,(3.5-r+pad)*step,col);
                        }
                    }
                }
            }
        }
    }

    // ──────────────────────────────────────────────────────────────────────────
    // Клиентские частицы
    // ──────────────────────────────────────────────────────────────────────────

    // 22 / 23  NeonParticle
    static final class NeonParticle {
        enum Kind { SPARK, MIST, RING, STAR, DUST }
        Kind kind;
        EffectPreset.Effect source;
        TrackedPlayer owner;
        long generation;
        double x, y, z, ox, oy, oz, vx, vy, vz;
        float size, hue, spin, gain, speed;
        int age, life;

        void advance() {
            ox=x; oy=y; oz=z;
            x += vx*speed;
            y += vy*speed;
            z += vz*speed;
            if (kind == Kind.SPARK) vy -= .004*speed;
            else if (kind == Kind.MIST) vy += .00035*speed;
            age++;
        }

        void draw(RenderFrame f) {
            double a=AnimationUtil.lerp(ox,x,f.partial);
            double b=AnimationUtil.lerp(oy,y,f.partial);
            double c=AnimationUtil.lerp(oz,z,f.partial);
            if (!f.visible(a,b,c,.42)) return;
            float u = (age+f.partial)/life;
            float fade = (1-u)*(1-u)*gain;
            if (source != EffectPreset.Effect.SHATTER) fade *= owner.alpha(f.partial);
            int color = f.color(source, hue+.16*u, fade);
            if ((color >>> 24) == 0) return;
            double r=size*(1-.45*u);
            double angle=spin*(age+f.partial)*speed;
            switch (kind) {
                case SPARK:
                    f.sprite(a,b,c,.38*r,2*r,angle,color);
                    break;
                case MIST:
                    f.orb(a,b,c,size*(1+u*1.6),color);
                    break;
                case RING:
                    f.ringSprite(a,b,c,size*(.4+u*2),color);
                    break;
                case STAR:
                    f.sprite(a,b,c,.22*r,1.8*r,angle,color);
                    f.sprite(a,b,c,1.8*r,.22*r,angle,color);
                    f.orb(a,b,c,r,color);
                    break;
                case DUST:
                    f.sprite(a,b,c,r,r,angle,color);
                    break;
            }
        }
    }

    // 23 / 23  ParticleSystem
    public static final class ParticleSystem {
        private final NeonParticle[] pool = new NeonParticle[ClientConfig.PARTICLE_CAPACITY];
        private final Random random = new Random();
        private int count, vanillaIndex;

        public ParticleSystem() {
            for (int i=0;i<pool.length;i++) pool[i] = new NeonParticle();
        }

        public int size() { return count; }

        public void clear() {
            while (count>0) pool[--count].owner=null;
            vanillaIndex = 0;
        }

        private void remove(int index) {
            NeonParticle dead = pool[index];
            dead.owner = null;
            pool[index] = pool[--count];
            pool[count] = dead;
        }

        private static int limit(ClientConfig.Snapshot cfg, ParticleStatus status) {
            if (status == null || status == ParticleStatus.MINIMAL) return 0;
            return status == ParticleStatus.DECREASED ? cfg.maxParticles/2 : cfg.maxParticles;
        }

        public void tick(InvisibleTracker tracker, ClientConfig.Snapshot cfg,
                         long now, ParticleStatus status) {
            int max = limit(cfg,status);
            if (max <= 0 || !cfg.enabled || tracker.size()==0) {
                clear();
                return;
            }
            while (count > max) remove(count-1);
            for (int i=count-1;i>=0;i--) {
                NeonParticle p=pool[i];
                if (p.owner.generation!=p.generation || !p.owner.target.valid
                        || p.age+1>=p.life || !cfg.active(p.source)) remove(i);
                else p.advance();
            }

            boolean reduced = status == ParticleStatus.DECREASED;
            for (int i=0;i<tracker.size() && count<max;i++) {
                TrackedPlayer t=tracker.get(i);
                if (t.shatter && cfg.active(EffectPreset.Effect.SHATTER)) {
                    int n=(int)((reduced ? 10 : 20)*cfg.intensity(EffectPreset.Effect.SHATTER));
                    for (int j=0;j<n && count<max;j++)
                        spawn(t, cfg, EffectPreset.Effect.SHATTER, j%3==0 ? NeonParticle.Kind.STAR : NeonParticle.Kind.SPARK, j);
                }
                if (t.state == TrackedPlayer.State.FADE_OUT) continue;
                if (reduced && ((now+i)&1L)!=0L) continue;
                float rate=cfg.intensity(EffectPreset.Effect.PARTICLES);
                int amount=(int)rate+(random.nextFloat()<rate%1f ? 1 : 0);
                for (int j=0;j<amount && count<max;j++) {
                    int k=random.nextInt(20);
                    NeonParticle.Kind type = k < 2 ? NeonParticle.Kind.MIST
                            : k == 2 ? NeonParticle.Kind.RING
                            : k < 5 ? NeonParticle.Kind.STAR : NeonParticle.Kind.DUST;
                    spawn(t,cfg,EffectPreset.Effect.PARTICLES,type,k);
                }
                if (count<max && cfg.active(EffectPreset.Effect.CORNER_SPARKS) &&
                        random.nextFloat()<.34f*cfg.intensity(EffectPreset.Effect.CORNER_SPARKS)) {
                    spawn(t,cfg,EffectPreset.Effect.CORNER_SPARKS,NeonParticle.Kind.SPARK,random.nextInt(4));
                }
            }
        }

        private void spawn(TrackedPlayer t, ClientConfig.Snapshot cfg, EffectPreset.Effect source, NeonParticle.Kind type, int i) {
            BlockTarget b=t.target;
            NeonParticle p=pool[count++];
            p.owner=t;
            p.generation=t.generation;
            p.source=source;
            p.kind=type;
            p.age=0;
            p.speed=Math.min(4f,cfg.speed(source));
            p.hue=random.nextFloat();
            p.spin=random.nextFloat()*.4f-.2f;
            p.life=12+random.nextInt(15);
            p.size=.012f+.015f*random.nextFloat();
            p.gain=b.heightAlpha()*.85f;
            double angle=random.nextDouble()*RenderFrame.TAU;
            double radius=.17+.37*random.nextDouble();
            double dx=Math.cos(angle), dz=Math.sin(angle);
            p.x=b.centerX+radius*dx;
            p.y=b.topY+.027;
            p.z=b.centerZ+radius*dz;
            p.vx=.006*dx;
            p.vz=.006*dz;
            p.vy=.012+.017*random.nextDouble();
            if (type==NeonParticle.Kind.MIST) { p.size=.12f; p.gain*=.19f; }
            if (type==NeonParticle.Kind.RING) { p.size=.053f; p.gain*=.6f; }
            if (source==EffectPreset.Effect.CORNER_SPARKS || source==EffectPreset.Effect.SHATTER) {
                int k=0;
                while (k+1<b.boxCount() && Math.abs(b.maxY(k)-b.topY)>1e-6) k++;
                p.x=(i&1)==0?b.minX(k):b.maxX(k);
                p.z=(i&2)==0?b.minZ(k):b.maxZ(k);
                p.vy=.045+random.nextDouble()*.063;
                p.vx=.018*dx;
                p.vz=.018*dz;
                if (source==EffectPreset.Effect.SHATTER) {
                    p.life=Math.min(cfg.fadeOutTicks, p.life);
                    p.vx*=3;
                    p.vz*=3;
                    if ((i&4)==0) p.x=b.minX(k)+(b.maxX(k)-b.minX(k))*random.nextDouble();
                    else p.z=b.minZ(k)+(b.maxZ(k)-b.minZ(k))*random.nextDouble();
                }
            }
            p.ox=p.x;
            p.oy=p.y;
            p.oz=p.z;
        }

        public void draw(RenderFrame f, ClientWorld world, PlayerEntity self, ParticleStatus status) {
            int n=Math.min(count,limit(f.cfg,status));
            for (int i=0;i<n;i++) {
                NeonParticle p=pool[i];
                if (p.owner.generation==p.generation && f.cfg.active(p.source)
                        && p.owner.canRender(world,self,f.cfg)) p.draw(f);
            }
        }

        public void vanilla(ClientWorld world, InvisibleTracker tracker, ClientConfig.Snapshot cfg,
                            ParticleStatus status, long now) {
            if (!cfg.active(EffectPreset.Effect.VANILLA_PARTICLES) || status==null || status==ParticleStatus.MINIMAL
                    || (status==ParticleStatus.DECREASED && (now&1L)!=0)) return;
            int n=tracker.size(), left=cfg.vanillaPerTick;
            if (n==0 || left==0) return;
            double phase=AnimationUtil.phase(now,0,100,cfg.speed(EffectPreset.Effect.VANILLA_PARTICLES));
            int start = (int) Math.floorMod(now, (long) n);
            for (int i=0;i<n && left>0;i++) {
                TrackedPlayer t=tracker.get((start+i)%n);
                if (t.state==TrackedPlayer.State.FADE_OUT ||
                        random.nextFloat()>.22f*cfg.intensity(EffectPreset.Effect.VANILLA_PARTICLES)) continue;
                BlockTarget b=t.target;
                IParticleData data;
                switch (vanillaIndex++ & 3) {
                    case 0: data=ParticleTypes.END_ROD; break;
                    case 1: data=ParticleTypes.FIREWORK; break;
                    case 2: data=ParticleTypes.ENCHANT; break;
                    default:
                        int rgb=ColorUtil.rgb(cfg,phase+i*.13);
                        data=new RedstoneParticleData((rgb>>16&255)/255f,
                                (rgb>>8&255)/255f,(rgb&255)/255f,.74f);
                }
                world.addParticle(data,b.centerX+random.nextDouble()-.5,b.topY+.08,
                        b.centerZ+random.nextDouble()-.5,0,.03,0);
                left--;
            }
        }
    }
}
