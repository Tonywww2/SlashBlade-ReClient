package com.tonywww.slashbladereclient.client;

import com.tonywww.slashbladereclient.HookStatus;
import com.tonywww.slashbladereclient.net.ReClientNetwork;
import com.tonywww.slashbladereclient.net.SlashMessage;
import mods.flammpfeil.slashblade.capability.concentrationrank.ConcentrationRankCapabilityProvider;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.util.VectorHelper;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Slashes and sounds of the player's own motion, in the moment the blade gets there. The server still makes the real
 * slashes, which do the damage. They arrive one round trip later, and those that have been shown by then stay hidden.
 */
final class ClientSlashes {
    /** After this long the server is not going to mention a slash or a sound any more. */
    private static final long PATIENCE_NANOS = 3_000_000_000L;
    /** The player moves on while a sound is on its way, so it comes from a slightly different place. */
    private static final double SOUND_REACH = 8;

    /** A combo state the blade went through. */
    record State(ResourceLocation combo, long start) {
        boolean is(ResourceLocation combo, long start) {
            return this.combo.equals(combo) && Math.abs(this.start - start) <= ClientSession.START_TOLERANCE_MS;
        }
    }

    /** @param entity what is on screen; null if it is the server's own slash */
    private record Slash(State state, int index, float roll, @Nullable OwnSlash entity, long nanos) {
    }

    /** @param sound null: whatever comes from exactly this place */
    private record Sound(@Nullable ResourceLocation sound, Vec3 place, long nanos) {
    }

    /** Server ids count up from zero. */
    private static int nextId = -0x5B000000;

    boolean enabled;
    /** Nested calls that play the motion. A slash made outside of them is not part of it. */
    private int playing;
    /** Slashes the current combo state has made. */
    private int count;
    /** After a correction the motion is caught up in one go. What it passes then has long been shown by the server. */
    private boolean silent;
    private final List<Slash> shown = new ArrayList<>();
    /** The server was faster; without a round trip in between that can happen. */
    private final List<Slash> early = new ArrayList<>();
    private final Set<Integer> hidden = new HashSet<>();
    private final List<Sound> heard = new ArrayList<>();

    void clear() {
        this.enabled = false;
        this.shown.clear();
        this.early.clear();
        this.hidden.clear();
        this.heard.clear();
        newState();
    }

    void onFrame() {
        this.playing = 0;
    }

    void enter() {
        this.playing++;
    }

    void leave() {
        this.playing--;
    }

    void newState() {
        this.count = 0;
        this.silent = false;
    }

    /** Whether the calls right now are those of SlashBlade's tick, and not of a combo change in the middle of it. */
    boolean isTick() {
        return this.playing == 1;
    }

    void caughtUp() {
        this.silent = false;
    }

    /** Moves the server did not accept lose their slashes. */
    void corrected(List<State> happened, boolean catchingUp) {
        this.silent = catchingUp;
        this.shown.removeIf(slash -> {
            if (happened.stream().anyMatch(state -> state.is(slash.state.combo, slash.state.start))) {
                return false;
            }
            slash.entity.discard();
            return true;
        });
    }

    private boolean active() {
        return this.enabled && this.playing > 0 && !this.silent && HookStatus.slashes();
    }

    /** Same place and look as in SlashBlade's {@code AttackManager#doSlash}. */
    void slash(LocalPlayer player, State state, float roll, int color, Vec3 offset, boolean mute, boolean critical) {
        if (this.playing == 0) {
            return;
        }
        int index = this.count++;
        long now = System.nanoTime();
        if (!active() || take(this.early, state.combo, state.start, index, roll, now)) {
            return;
        }
        Vec3 look = player.getLookAngle();
        Vec3 place = player.position().add(0, player.getEyeHeight() * 0.75, 0).add(look.scale(0.3F + offset.z))
                .add(VectorHelper.getVectorForRotation(-90.0F, player.getYRot()).scale(offset.y))
                .add(VectorHelper.getVectorForRotation(0, player.getYRot() + 90).scale(offset.z));
        OwnSlash slash = new OwnSlash(player.clientLevel);
        slash.setId(nextId--);
        slash.absMoveTo(place.x, place.y, place.z, player.getYRot(), 0);
        slash.setOwner(player);
        slash.setRotationRoll(roll);
        slash.setColor(color);
        slash.setMute(mute);
        slash.setIsCritical(critical);
        player.getCapability(ConcentrationRankCapabilityProvider.RANK_POINT)
                .ifPresent(rank -> slash.setRank(rank.getRankLevel(player.level().getGameTime())));
        player.clientLevel.putNonPlayerEntity(slash.getId(), slash);
        this.shown.add(new Slash(state, index, roll, slash, now));
    }

    void onServerSlash(SlashMessage message) {
        ResourceLocation combo = ReClientNetwork.comboName(message.combo());
        long now = System.nanoTime();
        if (take(this.shown, combo, message.start(), message.index(), message.roll(), now)) {
            this.hidden.add(message.entity());
        } else {
            this.early.add(new Slash(new State(combo, message.start()), message.index(), message.roll(), null, now));
        }
    }

    /** The same slash: by its angle, or by its number where both sides pick the angle at random. */
    private static boolean take(List<Slash> slashes, ResourceLocation combo, long start, int index, float roll, long now) {
        slashes.removeIf(slash -> now - slash.nanos > PATIENCE_NANOS);
        Slash found = null;
        for (Slash slash : slashes) {
            if (slash.state.is(combo, start) && (slash.roll == roll || slash.index == index && found == null)) {
                found = slash;
                if (slash.roll == roll) {
                    break;
                }
            }
        }
        return slashes.remove(found);
    }

    /** A slash from the server is about to enter the world. */
    boolean isKnown(EntitySlashEffect slash) {
        if (!this.hidden.remove(slash.getId())) {
            return false;
        }
        this.heard.add(new Sound(null, slash.position(), System.nanoTime()));
        return true;
    }

    /** Takes over a sound of the motion. Returns false when that is left to the server. */
    boolean sound(ClientLevel level, Vec3 place, SoundEvent sound, SoundSource source, float volume, float pitch) {
        if (!active()) {
            return false;
        }
        level.playLocalSound(place.x, place.y, place.z, sound, source, volume, pitch, false);
        this.heard.add(new Sound(sound.getLocation(), place, System.nanoTime()));
        return true;
    }

    /** Whether a sound that comes in now has been played here before. */
    boolean isKnown(SoundEvent sound, Vec3 place) {
        if (this.heard.isEmpty()) {
            return false;
        }
        long now = System.nanoTime();
        this.heard.removeIf(known -> now - known.nanos > PATIENCE_NANOS);
        for (Sound known : this.heard) {
            if (known.sound == null) {
                // The sound packet rounds to 1/8 block. One slash can make two sounds.
                if (known.place.distanceToSqr(place) < 0.05) {
                    return true;
                }
            } else if (known.sound.equals(sound.getLocation()) && known.place.distanceToSqr(place) < SOUND_REACH * SOUND_REACH) {
                this.heard.remove(known);
                return true;
            }
        }
        return false;
    }
}
