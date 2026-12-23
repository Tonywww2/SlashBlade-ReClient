package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Slashes planned for a tick of the motion wait for the blade on screen. In single player the server runs the same objects. */
@Mixin(value = ComboState.TimeLineTickAction.class, remap = false)
public abstract class TimeLineTickActionMixin {
    @Inject(method = "accept(Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("HEAD"))
    private void reclient$begin(LivingEntity user, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) {
            ClientSession.get().onTimeLine(true);
        }
    }

    @Inject(method = "accept(Lnet/minecraft/world/entity/LivingEntity;)V", at = @At("RETURN"))
    private void reclient$end(LivingEntity user, CallbackInfo ci) {
        if (Minecraft.getInstance().isSameThread()) {
            ClientSession.get().onTimeLine(false);
        }
    }
}
