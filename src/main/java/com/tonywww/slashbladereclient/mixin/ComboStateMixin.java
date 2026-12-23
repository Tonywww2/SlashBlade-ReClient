package com.tonywww.slashbladereclient.mixin;

import com.tonywww.slashbladereclient.client.ClientSession;
import com.tonywww.slashbladereclient.server.ServerSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The one call per entity tick that plays a combo state. The timeline decides which ticks that call stands for. */
@Mixin(value = ComboState.class, remap = false)
public abstract class ComboStateMixin {
    @Inject(method = "tickAction", at = @At("HEAD"), cancellable = true)
    private void reclient$playTimeline(LivingEntity user, CallbackInfo ci) {
        ComboState self = (ComboState) (Object) this;
        if (user instanceof ServerPlayer player) {
            ServerSession session = ServerSessions.get(player);
            if (session != null && session.onBladeTick(self)) {
                ci.cancel();
            }
        } else if (user instanceof Player player && player.isLocalPlayer()) {
            if (ClientSession.get().onBladeTick(self)) {
                ci.cancel();
            } else {
                ClientSession.get().beforeMotion();
            }
        }
    }

    @Inject(method = "tickAction", at = @At("RETURN"))
    private void reclient$played(LivingEntity user, CallbackInfo ci) {
        if (user instanceof Player player && player.isLocalPlayer()) {
            ClientSession.get().afterMotion();
        }
    }
}
