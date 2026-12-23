package com.tonywww.slashbladereclient.action;

import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Times the blade in one player's main hand. Every time here is a client millisecond: the client reads its own clock,
 * the server only ever moves to times the client has reported. SlashBlade keeps deciding what happens; this class only
 * decides how many 50 ms action ticks have passed when it is asked.
 */
public abstract class ActionClock {
    public static final int TICK_MS = 50;
    /**
     * When the held item gets its first tick. Without lag a server does that 0 to 50 ms after the click, this is the mean.
     * It must not coincide with a tick of the motion that starts with the same click: a dash would be past its target.
     */
    protected static final int FIRST_HOLD_TICK_MS = TICK_MS / 2;
    protected static final long NEVER = Long.MAX_VALUE;

    @Nullable
    protected ISlashBladeState state;
    /** Position on the timeline. */
    protected long now;
    /** When the current combo state began. */
    protected long start;
    /** When the button that is held now went down; negative while nothing is held. */
    protected long holdStart = -1;
    /** Hold ticks already played. */
    protected int holdTicks;
    /** Hotbar slot of {@link #state}: the same blade type in another slot is another blade. */
    private int slot = -1;
    /** Blades that were put away in the middle of a combo, by hotbar slot. */
    private final PutAway[] putAway = new PutAway[Inventory.getSelectionSize()];

    private record PutAway(ISlashBladeState blade, ResourceLocation combo, long start) {
    }

    public abstract Player player();

    /** Answers {@link ISlashBladeState#getElapsedTime} for the timed blade. */
    public abstract long elapsed(LivingEntity user);

    @Nullable
    public final ISlashBladeState state() {
        return this.state;
    }

    public final long start() {
        return this.start;
    }

    public final long now() {
        return this.now;
    }

    public final boolean holding() {
        return this.holdStart >= 0;
    }

    public final ResourceLocation combo() {
        return this.state == null ? ComboStateRegistry.NONE.getId() : this.state.getComboSeq();
    }

    public final boolean inCombo() {
        return this.state != null && !ComboStateRegistry.NONE.getId().equals(this.state.getComboSeq());
    }

    /** Something is running that needs exact time. */
    public final boolean active() {
        return holding() || inCombo();
    }

    protected final long exactElapsed() {
        return Math.max(0, (this.now - this.start) / TICK_MS);
    }

    /** SlashBlade put the blade into a combo state (setLastActionTime): the new state starts at the current position. */
    public void restart() {
        this.start = this.now;
    }

    /** Called around every combo change SlashBlade or another mod makes through the state. */
    public void beforeChange() {
    }

    public void afterChange() {
    }

    // Blade in hand -------------------------------------------------------

    @Nullable
    public static ISlashBladeState heldBlade(Player player) {
        ItemStack stack = player.getMainHandItem();
        if (stack.isEmpty() || !(stack.getItem() instanceof ItemSlashBlade)) {
            return null;
        }
        return stack.getCapability(ItemSlashBlade.BLADESTATE).orElse(null);
    }

    /** Follows the main hand. Returns false when it holds no blade. */
    public final boolean bind() {
        ISlashBladeState held = heldBlade(player());
        if (held == this.state) {
            return held != null;
        }
        int selected = player().getInventory().selected;
        catchUp();
        ISlashBladeState old = this.state;
        if (old instanceof ClockedState clocked) {
            clocked.reclient$setClock(null);
            if (selected != this.slot || held == null) {
                this.putAway[this.slot] = inCombo() ? new PutAway(old, old.getComboSeq(), this.start) : null;
            }
        }
        this.state = null;
        if (held != null) {
            if (old != null && selected == this.slot && sameBlade(old, held)) {
                // The stack was only replaced by a fresh copy of itself: the action goes on.
                if (!held.getComboSeq().equals(old.getComboSeq())) {
                    held.setComboSeq(old.getComboSeq());
                    held.setLastActionTime(old.getLastActionTime());
                }
            } else {
                PutAway before = this.putAway[selected];
                this.start = before != null && sameBlade(before.blade, held) ? resume(before, held.getComboSeq()) : NEVER;
                if (this.start == NEVER) {
                    long ticks = Math.max(0, player().level().getGameTime() - held.getLastActionTime());
                    this.start = this.now - ticks * TICK_MS;
                }
                this.putAway[selected] = null;
                bladeChanged(held);
            }
            this.state = held;
            this.slot = selected;
            ((ClockedState) held).reclient$setClock(this);
        } else {
            bladeChanged(null);
        }
        return held != null;
    }

    /** When the given state began, following the ends of the states since the blade was put away. */
    private long resume(PutAway before, ResourceLocation combo) {
        ResourceLocation at = before.combo;
        long began = before.start;
        // Bounded, because some states follow themselves until the player lands.
        for (int i = 0; i < 32; i++) {
            if (at.equals(combo)) {
                return began;
            }
            ComboState state = lookup(at);
            if (state == null) {
                break;
            }
            began += (long) timeoutTick(state) * TICK_MS;
            at = state.getNextOfTimeout(player());
        }
        return NEVER;
    }

    /** Moves an idle timeline to the present before it is used as a reference. */
    protected abstract void catchUp();

    /** Another blade (or none) is in the hand now; {@link #start} is already set for it. */
    protected void bladeChanged(@Nullable ISlashBladeState held) {
        this.holdStart = -1;
        this.holdTicks = 0;
    }

    private static boolean sameBlade(ISlashBladeState a, ISlashBladeState b) {
        return a.getTranslationKey().equals(b.getTranslationKey()) && a.getComboRoot().equals(b.getComboRoot());
    }

    public void unbind() {
        if (this.state instanceof ClockedState clocked) {
            clocked.reclient$setClock(null);
        }
        this.state = null;
        this.holdStart = -1;
        this.holdTicks = 0;
        Arrays.fill(this.putAway, null);
    }

    // Shared arithmetic ---------------------------------------------------

    @Nullable
    protected static ComboState lookup(ResourceLocation id) {
        return ComboStateRegistry.REGISTRY.get().getValue(id);
    }

    /** First whole tick on which SlashBlade lets this state time out ({@code timeoutMs < ticks * 50}). */
    protected static int timeoutTick(ComboState combo) {
        return Math.floorDiv(combo.getTimeoutMS(), TICK_MS) + 1;
    }

    protected final long nextTimeout() {
        if (!inCombo()) {
            return NEVER;
        }
        ComboState combo = lookup(this.state.getComboSeq());
        return combo == null ? NEVER : this.start + (long) timeoutTick(combo) * TICK_MS;
    }

    protected final long nextHoldTick() {
        return holding() ? this.holdStart + FIRST_HOLD_TICK_MS + (long) this.holdTicks * TICK_MS : NEVER;
    }

    /** How long the button is held, in whole ticks. This decides about Slash Arts, not the number of ticks played. */
    protected final int holdTicksAt(long time) {
        return holding() ? (int) Math.max(0, (time - this.holdStart) / TICK_MS) : 0;
    }
}
