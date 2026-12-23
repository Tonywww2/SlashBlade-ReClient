package com.tonywww.slashbladereclient.mixin.client;

import com.tonywww.slashbladereclient.client.ClientSession;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A motion that makes a sound for everybody around is silent on the client that plays it, until the server sends it. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
    @Inject(method = "playSeededSound(Lnet/minecraft/world/entity/player/Player;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
            at = @At("HEAD"), cancellable = true)
    private void reclient$soundOfMotion(@Nullable Player except, double x, double y, double z, Holder<SoundEvent> sound,
                                        SoundSource source, float volume, float pitch, long seed, CallbackInfo ci) {
        if (except == null && ClientSession.get().sound(x, y, z, sound.value(), source, volume, pitch)) {
            ci.cancel();
        }
    }
}
