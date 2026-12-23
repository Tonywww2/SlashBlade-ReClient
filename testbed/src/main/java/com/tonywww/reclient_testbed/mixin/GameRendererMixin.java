package com.tonywww.reclient_testbed.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@code -Dtestbed.skipRender=true}: no world rendering, so a machine without a GPU still reaches the frame cap. */
@Mixin(GameRenderer.class)
public abstract class GameRendererMixin {
    @Unique
    private static final boolean TESTBED_SKIP = Boolean.getBoolean("testbed.skipRender");

    @Inject(method = "renderLevel", at = @At("HEAD"), cancellable = true)
    private void testbed$skip(float partialTick, long nanos, PoseStack pose, CallbackInfo ci) {
        if (TESTBED_SKIP) {
            ci.cancel();
        }
    }
}
