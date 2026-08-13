package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientInputController;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftInputMixin {
    @Inject(method = "startUseItem()V", at = @At("HEAD"))
    private void slashbladeReclient$flushBeforeUse(CallbackInfo callbackInfo) {
        ClientInputController.flushNow();
    }

    @Inject(method = "startAttack()Z", at = @At("HEAD"))
    private void slashbladeReclient$flushBeforeAttack(CallbackInfoReturnable<Boolean> callbackInfo) {
        ClientInputController.flushNow();
    }
}