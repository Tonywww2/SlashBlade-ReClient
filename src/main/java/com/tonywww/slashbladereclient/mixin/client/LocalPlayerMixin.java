package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.world.InteractionHand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The server sends the player's own "is using an item" flag back. By then the button has usually moved again, and
 * vanilla would start or stop the use a second time. If the server really ends a use, the session is told separately.
 */
@Mixin(LocalPlayer.class)
public abstract class LocalPlayerMixin {
    @Shadow
    private InteractionHand usingItemHand;

    @Inject(method = "onSyncedDataUpdated", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;startUsingItem(Lnet/minecraft/world/InteractionHand;)V"))
    private void reclient$ignoreOldStart(EntityDataAccessor<?> key, CallbackInfo ci) {
        if (ClientSession.get().managing()) {
            ci.cancel();
        }
    }

    @Inject(method = "onSyncedDataUpdated", cancellable = true, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;stopUsingItem()V"))
    private void reclient$ignoreOldStop(EntityDataAccessor<?> key, CallbackInfo ci) {
        if (this.usingItemHand != InteractionHand.OFF_HAND && ClientSession.get().managing()) {
            ci.cancel();
        }
    }
}
