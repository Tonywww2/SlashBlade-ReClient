package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import net.minecraft.client.KeyMapping;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyMapping.class)
public abstract class KeyMappingMixin {
    @Shadow
    boolean isDown;

    /** Only real changes count: a held keyboard key repeats this call. */
    @Inject(method = "setDown", at = @At("HEAD"))
    private void reclient$keyMoved(boolean down, CallbackInfo ci) {
        if (down != this.isDown) {
            ClientSession.onKey((KeyMapping) (Object) this, down);
        }
    }
}
