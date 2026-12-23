package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.client.ClientProbe;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The client half of a move pushes the player around, tick by tick. This is what decides how far a dash goes. */
@Mixin(value = ComboState.class, remap = false, priority = 2000)
public abstract class ComboStateMixin {
    @Inject(method = "tickAction", at = @At("HEAD"))
    private void testbed$tick(LivingEntity user, CallbackInfo ci) {
        if (user.level().isClientSide()) {
            ClientProbe.moveTick((ComboState) (Object) this, user);
        }
    }
}
