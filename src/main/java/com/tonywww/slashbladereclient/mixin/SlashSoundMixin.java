package com.tonywww.slashbladereclient.mixin;

import com.tonywww.slashbladereclient.client.ClientSession;
import mods.flammpfeil.slashblade.util.AttackManager;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sounds of the motion itself. SlashBlade leaves them to the server; here the client plays its own in time. */
@Mixin(value = AttackManager.class, remap = false)
public abstract class SlashSoundMixin {
    @Inject(method = "playQuickSheathSoundAction", at = @At("HEAD"))
    private static void reclient$sheath(LivingEntity user, CallbackInfo ci) {
        reclient$play(user, SoundEvents.CHAIN_HIT);
    }

    @Inject(method = "playPiercingSoundAction", at = @At("HEAD"))
    private static void reclient$pierce(LivingEntity user, CallbackInfo ci) {
        reclient$play(user, SoundEvents.TRIDENT_THROW);
    }

    @Unique
    private static void reclient$play(LivingEntity user, SoundEvent sound) {
        if (user instanceof Player player && player.isLocalPlayer()) {
            ClientSession.get().sound(player.getX(), player.getY(), player.getZ(), sound, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }
}
