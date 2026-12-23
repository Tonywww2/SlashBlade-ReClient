package com.tonywww.slashbladereclient.client;

import com.tonywww.slashbladereclient.SlashBladeReClient;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.PlayLevelSoundEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = SlashBladeReClient.MOD_ID, value = Dist.CLIENT)
public final class ClientEvents {
    private ClientEvents() {
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        ClientSession.get().onLogin(event.getConnection());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientSession.get().reset();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onTick(TickEvent.ClientTickEvent event) {
        ClientSession.get().onTick(event);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntity(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof EntitySlashEffect slash && ClientSession.get().isKnown(slash)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onSound(PlayLevelSoundEvent.AtPosition event) {
        if (event.getLevel().isClientSide() && event.getSound() != null
                && ClientSession.get().isKnown(event.getSound().value(), event.getPosition())) {
            event.setCanceled(true);
        }
    }

    @Mod.EventBusSubscriber(modid = SlashBladeReClient.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Setup {
        private Setup() {
        }

        @SubscribeEvent
        public static void onSetup(FMLClientSetupEvent event) {
            event.enqueueWork(() -> KeyTimes.listen(Minecraft.getInstance().getWindow().getWindow()));
        }
    }
}
