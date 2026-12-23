package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import mods.flammpfeil.slashblade.network.MotionBroadcastMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/** Everybody nearby gets the player's motion, the player too, one round trip after it was already shown. */
@Mixin(value = MotionBroadcastMessage.class, remap = false)
public abstract class MotionBroadcastMessageMixin {
    @Inject(method = "setPoint", at = @At("HEAD"), cancellable = true)
    private static void reclient$ignoreOwnEcho(UUID playerId, String combo, long actionTime, CallbackInfo ci) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && player.getUUID().equals(playerId) && ClientSession.get().timing()) {
            ci.cancel();
        }
    }
}
