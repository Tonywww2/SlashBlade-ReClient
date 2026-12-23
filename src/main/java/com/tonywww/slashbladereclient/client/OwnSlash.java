package com.tonywww.slashbladereclient.client;

import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.sounds.SoundEvent;

/** A slash only this client has. Ending it and playing its sounds is the server's work for every other one. */
final class OwnSlash extends EntitySlashEffect {
    OwnSlash(ClientLevel level) {
        super(SlashBlade.RegistryEvents.SlashEffect, level);
    }

    @Override
    public void playSound(SoundEvent sound, float volume, float pitch) {
        if (!isSilent()) {
            level().playLocalSound(getX(), getY(), getZ(), sound, getSoundSource(), volume, pitch, false);
        }
    }

    @Override
    protected void tryDespawn() {
        if (getLifetime() < this.tickCount) {
            discard();
        }
    }
}
