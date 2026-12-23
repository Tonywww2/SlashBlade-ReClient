package com.tonywww.slashbladereclient.server;

import com.tonywww.slashbladereclient.SlashBladeReClient;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Sessions of the players whose client has this mod. Server thread only. */
@Mod.EventBusSubscriber(modid = SlashBladeReClient.MOD_ID)
public final class ServerSessions {
    private static final Map<UUID, ServerSession> SESSIONS = new HashMap<>();
    /** Where the player was before SlashBlade acted on its keys. */
    private static Vec3 placeBeforeKeys = Vec3.ZERO;

    private ServerSessions() {
    }

    @Nullable
    public static ServerSession get(ServerPlayer player) {
        if (player instanceof FakePlayer) {
            // Machines may carry the id of their owner.
            return null;
        }
        ServerSession session = SESSIONS.get(player.getUUID());
        if (session != null) {
            // Respawning replaces the player object.
            session.setPlayer(player);
        }
        return session;
    }

    public static ServerSession open(ServerPlayer player) {
        close(player);
        ServerSession session = new ServerSession(player);
        SESSIONS.put(player.getUUID(), session);
        return session;
    }

    private static void close(ServerPlayer player) {
        ServerSession old = SESSIONS.remove(player.getUUID());
        if (old != null) {
            old.unbind();
            SlashBladeReClient.LOGGER.info("Session of {} is over: {}", player.getGameProfile().getName(), old.stats);
        }
    }

    public static Map<UUID, ServerSession> all() {
        return SESSIONS;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onUse(PlayerInteractEvent.RightClickItem event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerSession session = get(player);
            if (session != null && session.refusesUse()) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeKeys(InputCommandEvent event) {
        placeBeforeKeys = event.getEntity().position();
    }

    /**
     * A dodge moves the player here first, and the client's next position is still the old one. If it arrives in the same
     * server tick, vanilla calls it a wrong move: it takes the dodge back, and for a round trip the player is not on the
     * ground, so a click in that time becomes an aerial move. With a fresh reference it is a position like any other.
     */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void afterKeys(InputCommandEvent event) {
        ServerPlayer player = event.getEntity();
        if (!player.position().equals(placeBeforeKeys) && get(player) != null) {
            player.connection.resetPosition();
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            close(player);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        SESSIONS.clear();
        TickRate.reset();
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            TickRate.onServerTick();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && event.player instanceof ServerPlayer player) {
            ServerSession session = get(player);
            if (session != null) {
                session.endTick();
            }
        }
    }
}
