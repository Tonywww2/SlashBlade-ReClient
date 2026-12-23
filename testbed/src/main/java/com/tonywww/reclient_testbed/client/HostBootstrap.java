package com.tonywww.reclient_testbed.client;

import com.tonywww.reclient_testbed.TestbedMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * {@code -Dtestbed.role=host}: creates a superflat world and opens it to LAN, so the player under test connects over
 * real TCP. The host itself only spectates. {@code -Dtestbed.role=solo}: the same world as a single player game, with
 * the player under test in it.
 */
final class HostBootstrap {
    private static boolean creating;
    private static boolean published;
    private static int idleTicks;
    private static int worlds;

    private HostBootstrap() {
    }

    /** Leaves the world; the next tick on the title screen creates a new one. */
    static void restart(Minecraft mc) {
        mc.level.disconnect();
        mc.clearLevel(new TitleScreen());
        creating = false;
    }

    static void tick(Minecraft mc) {
        // A pack may show a menu of its own, so any screen that stays counts as the title.
        idleTicks = mc.level == null && mc.screen != null && mc.getOverlay() == null ? idleTicks + 1 : 0;
        if (!creating && (mc.screen instanceof TitleScreen && mc.getOverlay() == null || idleTicks > 100)) {
            creating = true;
            boolean solo = "solo".equals(System.getProperty("testbed.role"));
            if (worlds == 0) {
                Conductor.switchReClient(true);
            }
            String name = "testbed" + (worlds++ == 0 ? "" : worlds);
            LevelSettings settings = new LevelSettings(name, solo ? GameType.SURVIVAL : GameType.SPECTATOR, false, Difficulty.EASY, true,
                    new GameRules(), WorldDataConfiguration.DEFAULT);
            mc.createWorldOpenFlows().createFreshLevel(name, settings, new WorldOptions(20261222L, false, false),
                    access -> access.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.FLAT).value()
                            .createWorldDimensions());
        }
        IntegratedServer server = mc.getSingleplayerServer();
        if ("solo".equals(System.getProperty("testbed.role"))) {
            return;
        }
        if (!published && server != null && mc.player != null && mc.level != null) {
            published = true;
            server.execute(() -> {
                // The peer is an offline development account on the loopback interface.
                server.setUsesAuthentication(false);
                mc.execute(() -> {
                    boolean ok = server.publishServer(GameType.SURVIVAL, false, Integer.getInteger("testbed.gamePort", 25565));
                    System.out.println("[" + TestbedMod.MOD_ID + "] host ready: " + ok);
                });
            });
        }
    }
}
