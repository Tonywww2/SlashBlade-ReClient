package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    /** Inputs are executed once per frame instead of once per client tick. */
    @Inject(method = "runTick", at = @At("HEAD"))
    private void reclient$frame(boolean renderLevel, CallbackInfo ci) {
        ClientSession.onFrame();
    }

    @Inject(method = "handleKeybinds", at = @At("HEAD"))
    private void reclient$tickKeys(CallbackInfo ci) {
        ClientSession.onTickKeys();
    }

    // The tick still starts uses on its own: clicks other mods inject, and a key held through a cooldown.

    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;startUseItem()V"))
    private void reclient$beforeUse(CallbackInfo ci) {
        ClientSession.get().beginVanillaUse();
    }

    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;startUseItem()V", shift = At.Shift.AFTER))
    private void reclient$afterUse(CallbackInfo ci) {
        ClientSession.get().endVanillaUse();
    }
}
