package com.tonywww.reclient_testbed.mixin;

import com.tonywww.reclient_testbed.client.ClientProbe;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Everything the player would hear, whether the server sent it or the client made it. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "playSound(DDDLnet/minecraft/sounds/SoundEvent;Lnet/minecraft/sounds/SoundSource;FFZJ)V", at = @At("HEAD"))
    private void testbed$heard(double x, double y, double z, SoundEvent sound, SoundSource source, float volume, float pitch,
                               boolean delayed, long seed, CallbackInfo ci) {
        ClientProbe.sound(sound.getLocation().getPath());
    }
}
