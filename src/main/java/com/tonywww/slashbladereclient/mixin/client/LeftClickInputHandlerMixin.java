package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import mods.flammpfeil.slashblade.client.LeftClickInputHandler;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The same click reaches ClientSession with its time; sending it twice would play it twice. */
@Mixin(value = LeftClickInputHandler.class, remap = false)
public abstract class LeftClickInputHandlerMixin {
    @Inject(method = "trySendLeftClickCombo", at = @At("HEAD"), cancellable = true)
    private static void reclient$handledBySession(Minecraft mc, CallbackInfo ci) {
        if (ClientSession.get().timing()) {
            ci.cancel();
        }
    }
}
