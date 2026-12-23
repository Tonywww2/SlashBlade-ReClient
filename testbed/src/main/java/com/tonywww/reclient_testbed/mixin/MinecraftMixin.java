package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.client.ClientProbe;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Records how the vanilla tick consumes use clicks. Observes only. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
    @Inject(method = "runTick", at = @At("HEAD"))
    private void testbed$beforeFrame(boolean renderLevel, CallbackInfo ci) {
        ClientProbe.beforeFrame();
    }

    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;startUseItem()V", ordinal = 0))
    private void testbed$clickUse(CallbackInfo ci) {
        if (ClientProbe.active()) {
            ClientProbe.log().log("cuse", "n", ClientProbe.clientTick(), "why", "click");
        }
    }

    @Inject(method = "handleKeybinds", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Minecraft;startUseItem()V", ordinal = 1))
    private void testbed$repeatUse(CallbackInfo ci) {
        if (ClientProbe.active()) {
            ClientProbe.log().log("cuse", "n", ClientProbe.clientTick(), "why", "repeat");
        }
    }
}
