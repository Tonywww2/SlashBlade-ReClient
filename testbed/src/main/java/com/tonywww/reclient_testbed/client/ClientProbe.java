package com.tonywww.reclient_testbed.client;

import com.tonywww.reclient_testbed.JsonLog;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.event.BladeMotionEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.network.MotionBroadcastMessage;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.file.Path;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.locks.LockSupport;

/** Client half: replays scripted input on the render thread and records what the client did with it. */
public final class ClientProbe {
    private static JsonLog log;
    private static int worlds;
    private static boolean started;
    private static int frames;
    private static double countedSince;
    private static int clientTick;
    /** {@code -Dtestbed.frames=true}: records what every single frame shows, a few thousand lines per minute. */
    private static final boolean FRAMES = Boolean.getBoolean("testbed.frames");

    // Client frame hitches: every stallEvery ms (randomised) one frame takes stallMs longer.
    private static volatile double stallEvery;
    private static volatile double stallMs;
    private static double nextStallAt;
    private static final Random STALLS = new Random(20261222L);

    private static ResourceLocation slotBefore;

    private ClientProbe() {
    }

    public static JsonLog log() {
        if (log == null) {
            log = new JsonLog(JsonLog.numbered(Path.of(System.getProperty("testbed.clientLog", "testbed-client.jsonl")), worlds));
        }
        return log;
    }

    /** The next line goes into the log of the next world. */
    static void nextWorld() {
        log().flush();
        log = null;
        worlds++;
    }

    public static int clientTick() {
        return clientTick;
    }

    public static boolean active() {
        return started;
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) {
            logPose();
            return;
        }
        clientTick++;
        Minecraft mc = Minecraft.getInstance();
        String role = System.getProperty("testbed.role");
        if ("host".equals(role) || "solo".equals(role)) {
            HostBootstrap.tick(mc);
            if ("host".equals(role)) {
                return;
            }
        }
        if (started && Boolean.getBoolean("testbed.skipRender") && mc.screen instanceof ReceivingLevelScreen
                && mc.level.hasChunk(mc.player.chunkPosition().x, mc.player.chunkPosition().z)) {
            // Waits for the chunk to be rendered, which never happens here.
            mc.setScreen(null);
        }
        if (!started && mc.level != null && mc.player != null && mc.getOverlay() == null
                && System.getProperty("testbed.plan") != null) {
            started = true;
            prepare(mc);
            Thread thread = new Thread(new Conductor(Path.of(System.getProperty("testbed.plan"))), "testbed-conductor");
            thread.setDaemon(true);
            thread.start();
        }
    }

    /** In a world, before its first trial. */
    static void prepare(Minecraft mc) {
        closeScreen(mc);
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
        mc.options.framerateLimit().set(Integer.getInteger("testbed.fps", 120));
        if ("solo".equals(System.getProperty("testbed.role"))) {
            LocalNet.install(mc);
        }
    }

    /** Guides and the like may open a screen by themselves; it would swallow the keys. */
    static void closeScreen(Minecraft mc) {
        if (mc.screen != null) {
            log().log("cclose", "screen", mc.screen.getClass().getName());
            mc.setScreen(null);
        }
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Opening event) {
        if (started) {
            log().log("cscreen", "screen", event.getNewScreen().getClass().getName());
        }
    }

    /** {@code <everyMs> <ms>}, or 0 to switch hitches off. */
    static void setStall(String spec) {
        String[] p = spec.split(" ");
        stallMs = p.length > 1 ? Double.parseDouble(p[1]) : 0;
        stallEvery = Double.parseDouble(p[0]);
    }

    /** Runs once per frame before the client ticks of that frame, where GLFW would have delivered real input. */
    public static void beforeFrame() {
        frames++;
        if (started && JsonLog.now() - countedSince >= 1000) {
            log().log("cfps", "frames", frames, "ms", JsonLog.now() - countedSince);
            frames = 0;
            countedSince = JsonLog.now();
        }
        if (stallMs > 0 && JsonLog.now() >= nextStallAt) {
            if (nextStallAt > 0) {
                double ms = stallMs * (0.7 + 0.6 * STALLS.nextDouble());
                log().log("cstall", "ms", ms);
                double until = JsonLog.now() + ms;
                while (JsonLog.now() < until) {
                    LockSupport.parkNanos((long) ((until - JsonLog.now()) * 1.0e6));
                }
            }
            nextStallAt = JsonLog.now() + stallEvery * (0.5 + STALLS.nextDouble());
        }
        if (slotBefore != null) {
            // Looked at one frame later, so that a mod which repairs the state right away is judged by its result.
            ResourceLocation after = heldCombo();
            if (after != null && started) {
                log().log("cslot", "n", clientTick, "before", slotBefore, "after", after);
            }
            slotBefore = null;
        }
        InputDriver.pump();
    }

    public static void beforeSlot() {
        if (slotBefore == null) {
            slotBefore = heldCombo();
        }
    }

    public static ResourceLocation heldCombo() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return null;
        }
        ItemStack stack = player.getMainHandItem();
        return stack.getCapability(ItemSlashBlade.BLADESTATE).map(s -> s.getComboSeq()).orElse(null);
    }

    /** Which tick of which move is on screen. */
    private static void logPose() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (started && player != null) {
            player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
                Map.Entry<Integer, ResourceLocation> pose = state.peekCurrentComboStateTicks(player);
                log().log("cpose", "n", clientTick, "combo", pose.getValue(), "tick", pose.getKey());
            });
        }
    }

    /** How far into which move the blade is drawn in this frame, with the arithmetic of SlashBlade's LayerSlashBlade. */
    @SubscribeEvent
    public static void onFrameDrawn(TickEvent.RenderTickEvent event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (!FRAMES || !started || event.phase != TickEvent.Phase.START || player == null) {
            return;
        }
        player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).ifPresent(state -> {
            Map.Entry<Integer, ResourceLocation> pose = state.peekCurrentComboStateTicks(player);
            log().log("cdraw", "combo", pose.getValue(), "ms", 50.0 * Math.max(0, pose.getKey() - 1 + event.renderTickTime));
        });
    }

    /** Slashes and projectiles that reach the client. Those a mod keeps out of the world are marked. */
    @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
    public static void onEntity(EntityJoinLevelEvent event) {
        if (FRAMES && started && event.getLevel().isClientSide()) {
            ResourceLocation type = ForgeRegistries.ENTITY_TYPES.getKey(event.getEntity().getType());
            if (type != null && type.getNamespace().equals(SlashBlade.MODID)) {
                log().log("cspawn", "type", type, "id", event.getEntity().getId(), "hidden", event.isCanceled());
            }
        }
    }

    /** SlashBlade plays one tick of the move that is running, with the count it goes by. */
    public static void moveTick(ComboState combo, LivingEntity user) {
        if (FRAMES && started && user instanceof LocalPlayer) {
            log().log("cact", "n", clientTick, "combo", ComboStateRegistry.REGISTRY.get().getKey(combo), "el", ComboState.getElapsed(user),
                    "x", user.getX(), "y", user.getY(), "z", user.getZ(), "vy", user.getDeltaMovement().y, "vz", user.getDeltaMovement().z,
                    "ground", user.onGround());
        }
    }

    public static void sound(String sound) {
        if (FRAMES && started) {
            log().log("csound", "sound", sound);
        }
    }

    /** What the client ends a trial with; the server logs the same as {@code sstate}. */
    static void logState() {
        Minecraft.getInstance().submit(() -> {
            LocalPlayer player = Minecraft.getInstance().player;
            if (player != null) {
                int slashes = 0;
                for (Entity entity : player.clientLevel.entitiesForRendering()) {
                    slashes += entity instanceof EntitySlashEffect ? 1 : 0;
                }
                log().log("cstate", "combo", heldCombo(), "using", player.isUsingItem(), "slot", player.getInventory().selected,
                        "slashes", slashes);
            }
        }).join();
    }

    /** Client side combo changes, split into local prediction and server broadcast. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBladeMotion(BladeMotionEvent event) {
        if (!started || !(event.getEntity() instanceof LocalPlayer player)) {
            return;
        }
        boolean net = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE)
                .walk(frames -> frames.limit(24).anyMatch(f -> f.getDeclaringClass() == MotionBroadcastMessage.class));
        log().log("ccombo", "n", clientTick, "gt", player.level().getGameTime(), "src", net ? "net" : "local",
                "combo", event.getCombo(), "at", event.getActionTime());
    }
}
