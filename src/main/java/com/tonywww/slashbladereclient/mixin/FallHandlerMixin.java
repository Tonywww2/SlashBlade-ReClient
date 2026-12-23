package com.tonywww.slashbladereclient.mixin;

import com.tonywww.slashbladereclient.server.ServerSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import mods.flammpfeil.slashblade.event.handler.FallHandler;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Landing ends an aerial move. Only a player who has taken off can land. */
@Mixin(value = FallHandler.class, remap = false)
public abstract class FallHandlerMixin {
    @Inject(method = "resetState", at = @At("HEAD"), cancellable = true)
    private static void reclient$landed(LivingEntity user, CallbackInfo ci) {
        if (user instanceof ServerPlayer player) {
            ServerSession session = ServerSessions.get(player);
            if (session != null && session.waitsForTakeOff()) {
                ci.cancel();
            }
        }
    }
}
