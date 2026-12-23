package com.tonywww.slashbladereclient.server;

import com.tonywww.slashbladereclient.SlashBladeReClient;
import net.minecraft.server.level.ServerPlayer;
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

    private ServerSessions() {
    }

    @Nullable
    public static ServerSession get(ServerPlayer player) {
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
