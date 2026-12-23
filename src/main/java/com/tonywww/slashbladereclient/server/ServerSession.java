package com.tonywww.slashbladereclient.server;

import com.tonywww.slashbladereclient.ReClientConfig;
import com.tonywww.slashbladereclient.action.ActionClock;
import com.tonywww.slashbladereclient.mixin.LivingEntityInvoker;
import com.tonywww.slashbladereclient.net.InputMessage;
import com.tonywww.slashbladereclient.net.RateMessage;
import com.tonywww.slashbladereclient.net.ReClientNetwork;
import com.tonywww.slashbladereclient.net.ResultMessage;
import com.tonywww.slashbladereclient.net.SlashMessage;
import com.tonywww.slashbladereclient.net.SyncMessage;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.entity.EntitySlashEffect;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * The server's copy of one player's action timeline.
 *
 * <p>It never runs ahead of the times the client has reported. Packets arrive in order, so a report for time T also
 * says that every input before T is already here; the timeline therefore never has to go back. Each passed tick is
 * played through SlashBlade's own resolve and tick calls, exactly once.
 */
public final class ServerSession extends ActionClock {
    /**
     * Landing checks and the like run in entity ticks, which do not coincide on both sides. For combo states that began
     * that way the client's start time is taken if it is this close. Inputs and timeouts are exact and get no slack.
     */
    private static final int START_TOLERANCE_MS = 100;

    private enum Phase {
        /** Nothing of ours is running: a combo change now comes from the server itself. */
        IDLE,
        /** Between the time stamp of an input and the client's result for it. */
        INPUT,
        /** Playing passed ticks. */
        STEP
    }

    private ServerPlayer player;
    private Phase phase = Phase.IDLE;
    private boolean resolving;
    private boolean pushPending;
    private boolean startIsLoose;

    /** Newest client time that is confirmed. */
    private long horizon;
    /** Action ticks of the current combo state already played. */
    private long done;
    /** What the client's clock said in its last report, and when that arrived. */
    private long lastTime;
    private long lastArrivalNanos;
    private long lastTickNanos;
    private long credit;
    private double silentMs;
    /** The server started the running action itself; the client does not report ticks for it yet. */
    private boolean serverDriven;
    private int lastSeq;
    /** Time of an input whose other packets have not come for so long that the timeline went on; negative without one. */
    private long overdue = -1;
    /** The client did not act on the press that comes now, so it must do nothing here either. */
    private boolean idlePress;
    /** Counts combo changes, to notice one that happened inside a call. */
    private int changes;
    /** Height at which the server started an aerial move by itself, until the client is seen to follow; NaN otherwise. */
    private double takeOff = Double.NaN;

    /** The client shows slashes by itself and has to hear which of them these are. */
    private boolean announcing;
    /** Nested calls that play the motion. A slash made outside of them is not part of it. */
    private int playing;
    /** Nested calls that make a slash: other mods add slashes of their own to one. */
    private int slashing;
    /** Slashes the current combo state has made, and the number of the one being made. */
    private int slashes;
    private int slash;

    public final Stats stats = new Stats();

    public static final class Stats {
        public int inputs;
        public int corrected;
        public int pushed;
        public int clamped;
        public int late;
        public long steps;
        public long ticks;
        /** All time spent in this class, and the part of it that SlashBlade's own code took. */
        public long nanos;
        public long nativeNanos;

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d inputs, %d corrected, %d changes by the server, %d clamped, %.4f ms per tick",
                    this.inputs, this.corrected, this.pushed, this.clamped,
                    (this.nanos - this.nativeNanos) / 1.0e6 / Math.max(1, this.ticks));
        }
    }

    ServerSession(ServerPlayer player) {
        this.player = player;
        this.credit = ReClientConfig.TIME_CREDIT_MS.get();
        this.lastArrivalNanos = this.lastTickNanos = System.nanoTime();
    }

    void setPlayer(ServerPlayer player) {
        if (player != this.player) {
            unbind();
            this.player = player;
        }
    }

    @Override
    public Player player() {
        return this.player;
    }

    @Override
    public long elapsed(LivingEntity user) {
        return exactElapsed();
    }

    @Override
    public void restart() {
        super.restart();
        this.takeOff = Double.NaN;
        this.slashes = 0;
        this.done = 0;
        this.changes++;
        this.startIsLoose = this.phase == Phase.IDLE || this.phase == Phase.STEP && !this.resolving;
    }

    @Override
    protected void catchUp() {
        if (!active()) {
            this.horizon = Math.max(this.horizon, estimate());
            this.now = Math.max(this.now, this.horizon);
        }
    }

    @Override
    protected void bladeChanged(@Nullable ISlashBladeState held) {
        super.bladeChanged(held);
        this.slashes = 0;
        ComboState combo = held == null ? null : lookup(held.getComboSeq());
        // Ticks that passed in the inventory are not played again, except that a state which is over has to end.
        this.done = combo == null ? 0 : Math.min(exactElapsed(), timeoutTick(combo) - 1L);
    }

    // Reports from the client ---------------------------------------------

    /** Checks a reported time against real time and moves the confirmed end of the timeline there. */
    private long confirm(long time, long arrivalNanos) {
        long wall = Math.max(0, (arrivalNanos - this.lastArrivalNanos) / 1_000_000L);
        // The fraction of a millisecond counts next time: many reports must not add up to more time than few.
        this.lastArrivalNanos += wall * 1_000_000L;
        this.silentMs = 0;
        // A little more than real time, so that the allowance grows back after it was needed.
        long allowed = this.credit + wall + wall / 20;
        long step = time - this.horizon;
        if (step < 0) {
            this.stats.late++;
            step = 0;
        } else if (step > allowed && active()) {
            // While nothing runs, a jump hurries nothing.
            this.stats.clamped++;
            step = allowed;
        }
        this.credit = Math.max(0, Math.min(ReClientConfig.TIME_CREDIT_MS.get(), allowed - step));
        this.horizon += step;
        this.lastTime = Math.min(time, this.horizon);
        return this.horizon;
    }

    /** First message of a session: whatever the client calls "now" becomes the origin. */
    public void begin(long time, long arrivalNanos, boolean announcing) {
        unbind();
        this.announcing = announcing;
        this.horizon = this.now = this.lastTime = time;
        this.lastArrivalNanos = arrivalNanos;
        this.credit = ReClientConfig.TIME_CREDIT_MS.get();
        this.silentMs = 0;
        this.serverDriven = false;
        this.phase = Phase.IDLE;
        this.overdue = -1;
        this.idlePress = false;
        bind();
    }

    /** Runs right before the vanilla packet it belongs to. */
    public void onInput(InputMessage message, long arrivalNanos) {
        long begin = System.nanoTime();
        this.stats.inputs++;
        this.lastSeq = message.seq();
        this.overdue = -1;
        this.idlePress = message.kind() == InputMessage.IDLE_PRESS;
        long reported = Math.max(this.lastTime, message.time());
        long time = confirm(message.time(), arrivalNanos);
        this.serverDriven = false;
        if (!bind()) {
            return;
        }
        // After a long silence the timeline has gone on without the client. What was played stays, but the inputs that
        // arrive late are judged at the times they were made.
        advanceBetweenTicks(Math.min(time, reported));
        time = this.now = Math.min(this.now, reported);
        this.phase = Phase.INPUT;
        if (this.startIsLoose && inCombo() && ReClientNetwork.comboId(combo()) == message.combo()) {
            long clientStart = message.time() - message.comboAge();
            if (clientStart != this.start && Math.abs(clientStart - this.start) <= START_TOLERANCE_MS) {
                this.start = clientStart;
                this.done = Math.max(0, (this.now - this.start) / TICK_MS);
                this.startIsLoose = false;
            }
        }
        if (message.kind() == InputMessage.PRESS && !this.player.isUsingItem()) {
            this.holdStart = time;
            this.holdTicks = 0;
        }
        if ((message.kind() == InputMessage.RELEASE || message.kind() == InputMessage.DROP) && holding()) {
            int held = holdTicksAt(time);
            if (held < ReClientConfig.MIN_ART_HOLD_TICKS.get() || message.kind() == InputMessage.DROP) {
                // Below the configured minimum the release counts as a tap: SlashBlade ignores up to two ticks.
                held = Math.min(held, 2);
            }
            int extra = this.player.getTicksUsingItem() - held;
            if (extra > 0) {
                ((LivingEntityInvoker) this.player).reclient$setUseItemRemaining(this.player.getUseItemRemainingTicks() + extra);
            }
        }
        this.stats.nanos += System.nanoTime() - begin;
    }

    /** Runs right after the vanilla packet: compares what the client showed with what SlashBlade decided here. */
    public void onResult(ResultMessage message) {
        this.phase = Phase.IDLE;
        this.idlePress = false;
        if (this.state == null) {
            return;
        }
        int combo = ReClientNetwork.comboId(combo());
        if (this.overdue >= 0) {
            // The vanilla packet ran just now, but the input still counts from when it was made.
            this.now = Math.min(this.now, this.overdue);
            if (combo == message.combo() && message.start() == this.overdue) {
                this.start = this.overdue;
            }
            this.overdue = -1;
        }
        if (!this.player.isUsingItem()) {
            this.holdStart = -1;
            this.holdTicks = 0;
        } else if (!holding() && message.holding()) {
            this.holdStart = this.now;
            this.holdTicks = 0;
        }
        boolean same = combo == message.combo() && message.holding() == holding()
                && (!inCombo() || this.start == message.start());
        if (!same) {
            this.stats.corrected++;
            send(message.seq());
        }
        this.pushPending = false;
    }

    public void onBeat(long time, boolean running, long arrivalNanos) {
        long begin = System.nanoTime();
        confirm(time, arrivalNanos);
        this.overdue = -1;
        this.idlePress = false;
        if (this.phase == Phase.INPUT) {
            this.phase = Phase.IDLE;
            this.pushPending = true;
        }
        waitsForTakeOff();
        // A client that reports nothing running while an action runs here cannot time it.
        this.serverDriven = !running && active();
        if (!this.serverDriven && bind() && active()) {
            // At once, not in the next server tick: until then a dash can carry the player past what this tick should hit.
            advanceBetweenTicks(this.horizon);
            push();
        }
        this.stats.nanos += System.nanoTime() - begin;
    }

    public boolean refusesUse() {
        return this.idlePress;
    }

    private void send(int seq) {
        ReClientNetwork.sendTo(this.player, new SyncMessage(seq, this.player.getInventory().selected,
                ReClientNetwork.comboId(combo()), this.start, holding()));
    }

    void sendRate(RateMessage message) {
        ReClientNetwork.sendTo(this.player, message);
    }

    // Combo changes that do not come from an input --------------------------

    @Override
    public void beforeChange() {
        if (this.phase == Phase.IDLE && !this.serverDriven) {
            catchUp();
            this.serverDriven = true;
        }
        this.playing++;
    }

    @Override
    public void afterChange() {
        // Timeouts happen on both sides by themselves. Everything else that is not an input is news for the client.
        if (this.phase == Phase.IDLE || this.phase == Phase.STEP && !this.resolving) {
            this.pushPending = true;
            ComboState combo = lookup(combo());
            if (combo != null && combo.isAerial()) {
                this.takeOff = this.player.getY();
            }
        }
        this.playing--;
    }

    /**
     * The client is still standing on the ground, because it has not heard yet that it is in an aerial move now. What it
     * reports until then is no landing, and must not end that move.
     */
    public boolean waitsForTakeOff() {
        if (Math.abs(this.player.getY() - this.takeOff) > 0.1) {
            this.takeOff = Double.NaN;
        }
        return !Double.isNaN(this.takeOff);
    }

    // Slashes ---------------------------------------------------------------

    public void beforeSlash() {
        if (this.slashing++ == 0) {
            this.slash = this.playing > 0 ? this.slashes++ : -1;
        }
    }

    /** The slash exists and is about to enter the world. */
    public void onSlash(EntitySlashEffect entity) {
        if (this.announcing && this.slashing == 1 && this.slash >= 0) {
            // An input that was split by a long outage began when it was made, see onResult.
            long start = this.overdue >= 0 && this.start > this.overdue ? this.overdue : this.start;
            ReClientNetwork.sendTo(this.player, new SlashMessage(entity.getId(), ReClientNetwork.comboId(combo()), start,
                    this.slash, entity.getRotationRoll()));
        }
    }

    public void afterSlash() {
        this.slashing--;
    }

    /** What the client's clock shows on a packet that arrives now. An idle client reports once per second. */
    private long estimate() {
        long since = Math.max(0, (System.nanoTime() - this.lastArrivalNanos) / 1_000_000L);
        return this.lastTime + (long) (Math.min(since, 2000) * TickRate.factor());
    }

    // Playing the timeline ------------------------------------------------

    /**
     * SlashBlade's own once-per-tick call for the blade in hand. Returns true when the ticks were played here and the
     * native call must not run.
     */
    public boolean onBladeTick(ComboState called) {
        if (this.phase == Phase.STEP) {
            return false;
        }
        this.playing = this.slashing = 0;
        long begin = System.nanoTime();
        // A stalled server must not look like a silent client, so one server tick counts for 100 ms at most.
        double passed = Math.min(100.0, (begin - this.lastTickNanos) / 1.0e6);
        this.lastTickNanos = begin;
        this.stats.ticks++;
        waitsForTakeOff();
        if (!bind() || !active() || lookup(combo()) != called) {
            return false;
        }
        this.silentMs += passed;
        if (this.phase == Phase.INPUT) {
            // The packets of one input can arrive in different ticks. Nothing moves until the rest of it is here.
            if (this.silentMs <= ReClientConfig.PATIENCE_MS.get()) {
                return true;
            }
            this.phase = Phase.IDLE;
            this.overdue = this.now;
            if (!this.player.isUsingItem()) {
                this.holdStart = -1;
                this.holdTicks = 0;
            }
        }
        if (this.serverDriven) {
            this.horizon = Math.max(this.horizon, estimate());
        } else if (this.silentMs > ReClientConfig.PATIENCE_MS.get()) {
            this.horizon += (long) (passed * TickRate.factor());
        }
        advance(this.horizon);
        this.stats.nanos += System.nanoTime() - begin;
        return true;
    }

    public void endTick() {
        if (this.phase == Phase.IDLE && holding() && !this.player.isUsingItem()) {
            holdWasEnded();
        }
        push();
    }

    /** Tells the client about changes it could not foresee. */
    private void push() {
        if (this.pushPending && this.phase == Phase.IDLE) {
            this.pushPending = false;
            if (bind()) {
                this.stats.pushed++;
                send(this.lastSeq);
            }
        }
    }

    /** True when the hold ticks of the item in use are played by this timeline instead of by the entity tick. */
    public boolean ownsHold() {
        return this.phase != Phase.STEP && holding() && this.state != null
                && ActionClock.heldBlade(this.player) == this.state && this.player.getUseItem() == this.player.getMainHandItem();
    }

    /**
     * Some moves push the player here as well, although the client does the moving. After its own tick vanilla puts the
     * player back for that reason; without it the client's next position would count as a wrong move.
     */
    private void advanceBetweenTicks(long to) {
        Level level = this.player.level();
        Vec3 place = this.player.position();
        boolean onGround = this.player.onGround();
        advance(to);
        if (!this.player.position().equals(place) && this.player.level() == level) {
            this.player.absMoveTo(place.x, place.y, place.z);
            this.player.setOnGround(onGround);
        }
    }

    private void advance(long to) {
        if (this.phase == Phase.STEP) {
            return;
        }
        Phase outer = this.phase;
        this.phase = Phase.STEP;
        long end = Math.max(this.now, to);
        try {
            while (true) {
                long action = inCombo() ? this.start + (this.done + 1) * TICK_MS : NEVER;
                long hold = nextHoldTick();
                long next = Math.min(action, hold);
                if (next > to) {
                    break;
                }
                this.now = next;
                this.stats.steps++;
                int before = this.changes;
                long nativeBegin = System.nanoTime();
                if (hold == next) {
                    this.holdTicks++;
                    if (this.player.isUsingItem()) {
                        ((LivingEntityInvoker) this.player).reclient$updateUsingItem(this.player.getUseItem());
                    } else {
                        holdWasEnded();
                    }
                }
                // Same order as an entity tick: the held item first, then the blade in the inventory.
                if (this.changes != before) {
                    playActionTick();
                } else if (action == next) {
                    this.done++;
                    playActionTick();
                }
                this.stats.nativeNanos += System.nanoTime() - nativeBegin;
            }
        } finally {
            this.now = end;
            this.phase = outer;
        }
    }

    /** Something other than the button ended the use. The client only believes this channel, not the vanilla flag. */
    private void holdWasEnded() {
        this.holdStart = -1;
        this.holdTicks = 0;
        this.pushPending = true;
    }

    private void playActionTick() {
        ResourceLocation id;
        this.resolving = true;
        try {
            id = this.state.resolvCurrentComboState(this.player);
        } finally {
            this.resolving = false;
        }
        ComboState combo = lookup(id);
        if (combo == null) {
            combo = ComboStateRegistry.NONE.get();
        }
        this.playing++;
        combo.tickAction(this.player);
        this.playing--;
    }
}
