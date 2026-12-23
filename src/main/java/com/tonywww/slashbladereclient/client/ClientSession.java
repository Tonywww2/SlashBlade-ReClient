package com.tonywww.slashbladereclient.client;

import com.tonywww.slashbladereclient.HookStatus;
import com.tonywww.slashbladereclient.ReClientConfig;
import com.tonywww.slashbladereclient.SlashBladeReClient;
import com.tonywww.slashbladereclient.action.ActionClock;
import com.tonywww.slashbladereclient.mixin.LivingEntityInvoker;
import com.tonywww.slashbladereclient.mixin.client.MinecraftInvoker;
import com.tonywww.slashbladereclient.net.BeatMessage;
import com.tonywww.slashbladereclient.net.HelloMessage;
import com.tonywww.slashbladereclient.net.InputMessage;
import com.tonywww.slashbladereclient.net.RateMessage;
import com.tonywww.slashbladereclient.net.ReClientNetwork;
import com.tonywww.slashbladereclient.net.ResultMessage;
import com.tonywww.slashbladereclient.net.SyncMessage;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.capability.inputstate.IInputState;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.client.SlashBladeKeyMappings;
import mods.flammpfeil.slashblade.event.BladeMotionEvent;
import mods.flammpfeil.slashblade.network.LeftClickComboMessage;
import mods.flammpfeil.slashblade.network.NetworkManager;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.HitResult;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

/**
 * The player's own side of the timeline. Key times are taken when the key moves, judged with SlashBlade's rules on the
 * next frame and shown at once; the server gets the same times and judges again.
 */
public final class ClientSession extends ActionClock {
    private static final ClientSession INSTANCE = new ClientSession();
    /** Landing and the like is noticed in ticks of its own on each side, so such states may begin this far apart. */
    private static final int START_TOLERANCE_MS = 150;
    private static final int IDLE_BEAT_MS = 1000;
    private static final int MAX_PENDING = 64;
    private static final byte NONE = -1;

    private record KeyEvent(KeyMapping key, boolean down, long nanos) {
    }

    /** An input the server may still disagree with. */
    private static final class Pending {
        final int seq;
        final byte kind;
        final long time;
        final EnumSet<InputCommand> commands;
        final int holdTicks;

        Pending(int seq, byte kind, long time, EnumSet<InputCommand> commands, int holdTicks) {
            this.seq = seq;
            this.kind = kind;
            this.time = time;
            this.commands = commands;
            this.holdTicks = holdTicks;
        }
    }

    private final Minecraft mc = Minecraft.getInstance();
    private volatile List<KeyMapping> used;
    private final ArrayDeque<KeyEvent> moved = new ArrayDeque<>();
    private final ArrayDeque<Pending> pending = new ArrayDeque<>();
    private final CommandSnapshot commands = new CommandSnapshot();

    /** Set when joining; the hooks and the config decide it. */
    private boolean enabled;
    /** The server has this mod: times are reported and this clock decides. Otherwise only the click handling changes. */
    private boolean linked;
    private int minArtHoldTicks = 3;
    private int bufferMs;

    // What the client shows is counted in client ticks, like SlashBlade does; judging uses milliseconds.
    private int ticks;
    private int startTick;
    /** Tick at which the next state continues what rendering already showed of it; negative unless a state is ending. */
    private int shownAfterTimeout = -1;
    private boolean exact;
    private int looking;
    private boolean redirecting;
    private boolean inHoldTick;
    private int changes;
    private long retryTimeout;
    /** The current state came from landing or holding, not from an input or a timeout: the server finds that out too. */
    private boolean followUp;
    /** The state before the current one. */
    private ResourceLocation previous = ComboStateRegistry.NONE.getId();
    private long previousStart;

    // The input being executed.
    private byte kind = NONE;
    private long inputTime;
    private int baseCombo;
    private long baseAge;
    private boolean sent;
    private boolean foreign;
    private boolean cooling;
    private boolean unwanted;
    private int seq;
    private int releasedTicks;
    private int changesBefore;
    private EnumSet<InputCommand> inputCommands = EnumSet.noneOf(InputCommand.class);

    // A click that came before the combo accepted it.
    private byte early = NONE;
    private long earlyTime;
    private long earlyChecked;

    private long lastReport;
    private boolean reportedRunning;
    private boolean wasPaused;

    private ClientSession() {
    }

    public static ClientSession get() {
        return INSTANCE;
    }

    @Override
    public Player player() {
        return this.mc.player;
    }

    // Connection ----------------------------------------------------------

    void onLogin(net.minecraft.network.Connection connection) {
        reset();
        this.enabled = HookStatus.ok() && ReClientConfig.ENABLED.get();
        if (this.enabled && ReClientNetwork.isPresent(connection)) {
            ClientClock.reset();
            ReClientNetwork.sendToServer(new HelloMessage(ClientClock.now(), 0, 0));
        } else if (this.enabled) {
            SlashBladeReClient.LOGGER.info("This server does not have the mod: reduced mode");
        }
    }

    public void onHello(HelloMessage message) {
        SlashBladeReClient.LOGGER.info("Input takeover is active");
        this.linked = true;
        this.minArtHoldTicks = message.minArtHoldTicks();
        this.bufferMs = message.inputBufferMs();
        this.now = this.lastReport = ClientClock.now();
        bind();
    }

    public void onRate(RateMessage message) {
        ClientClock.setRate(message.percent() / 100.0);
    }

    void reset() {
        unbind();
        this.early = NONE;
        this.linked = this.enabled = false;
        this.moved.clear();
        this.pending.clear();
        this.commands.useDown = this.commands.attackDown = this.commands.specialDown = this.commands.summonDown = false;
        this.kind = NONE;
        this.sent = this.foreign = this.exact = false;
        this.looking = 0;
        this.reportedRunning = false;
    }

    /** The player holds a blade and this mod handles its keys. */
    public boolean managing() {
        return this.enabled && this.mc.player != null && heldBlade(this.mc.player) != null;
    }

    /** The blade in hand is timed here, so what the server echoes about it is old news. */
    public boolean timing() {
        return this.linked && this.state != null;
    }

    // Answers for SlashBlade ----------------------------------------------

    @Override
    public long elapsed(LivingEntity user) {
        if (this.exact) {
            return exactElapsed();
        }
        long shown = this.ticks - this.startTick + 1L;
        if (this.looking == 0 && inCombo()) {
            // Only this clock may let a state time out; other callers see the last tick before that.
            ComboState combo = lookup(this.state.getComboSeq());
            if (combo != null) {
                shown = Math.min(shown, timeoutTick(combo) - 1L);
            }
        }
        return Math.max(0, shown);
    }

    /** Rendering looks past the end of a state on purpose; it does not change anything. */
    public void look(boolean on) {
        this.looking += on ? 1 : -1;
    }

    @Override
    public void restart() {
        super.restart();
        this.changes++;
        this.retryTimeout = 0;
        this.startTick = this.shownAfterTimeout >= 0 ? this.ticks + 1 - this.shownAfterTimeout : this.ticks;
    }

    @Override
    public void beforeChange() {
        this.previous = combo();
        this.previousStart = this.start;
    }

    @Override
    public void afterChange() {
        this.followUp = this.kind == NONE && this.shownAfterTimeout < 0;
    }

    @Override
    protected void catchUp() {
        this.now = Math.max(this.now, ClientClock.now());
    }

    @Override
    protected void bladeChanged(@Nullable ISlashBladeState held) {
        super.bladeChanged(held);
        this.startTick = this.ticks - (int) Math.min(exactElapsed(), 100_000);
        this.followUp = false;
        this.pending.clear();
        this.retryTimeout = 0;
    }

    // Keys ----------------------------------------------------------------

    /** The keys whose movements are executed here. */
    static List<KeyMapping> keys() {
        ClientSession session = INSTANCE;
        if (session.used == null && session.mc.options != null) {
            session.used = List.of(session.mc.options.keyUse, session.mc.options.keyAttack,
                    SlashBladeKeyMappings.KEY_SPECIAL_MOVE, SlashBladeKeyMappings.KEY_SUMMON_BLADE);
        }
        return session.used == null ? List.of() : session.used;
    }

    /** Every press and release of every key binding passes here. */
    public static void onKey(KeyMapping key, boolean down) {
        ClientSession session = INSTANCE;
        if (session.enabled && session.mc.player != null && keys().contains(key)) {
            session.moved.add(new KeyEvent(key, down, KeyTimes.take(key, down)));
        }
    }

    /** Start of every frame, before its client ticks. Inputs are executed here. */
    public static void onFrame() {
        ClientSession session = INSTANCE;
        KeyTimes.frame();
        ClientClock.frame(session.mc.isPaused());
        session.wasPaused |= session.mc.isPaused();
        LocalPlayer player = session.mc.player;
        if (player == null) {
            session.moved.clear();
        } else if (session.linked) {
            session.frame(player);
        }
    }

    /**
     * Without the mod on the server, inputs stay on client ticks: the server counts its own ticks, and SlashBlade's
     * prediction for that only fits clicks in the same rhythm. They are still executed one by one, so none gets lost.
     */
    public static void onTickKeys() {
        ClientSession session = INSTANCE;
        LocalPlayer player = session.mc.player;
        if (!session.linked && player != null) {
            session.runKeys(player, session.managing(), 0);
        }
    }

    private void runKeys(LocalPlayer player, boolean blade, long time) {
        KeyEvent event;
        while ((event = this.moved.poll()) != null) {
            track(event);
            if (blade) {
                handle(player, event, Math.min(time, ClientClock.at(event.nanos)));
            }
        }
    }

    private void frame(LocalPlayer player) {
        boolean blade = bind();
        long time = ClientClock.now();
        runKeys(player, blade, time);
        if (blade && !this.mc.isPaused()) {
            advance(time);
            if (this.early != NONE) {
                playEarlyClick(player, time);
            }
            report(time);
        }
    }

    private void track(KeyEvent event) {
        Options options = this.mc.options;
        if (event.key == options.keyUse) {
            this.commands.useDown = event.down;
        } else if (event.key == options.keyAttack) {
            this.commands.attackDown = event.down;
        } else if (event.key == SlashBladeKeyMappings.KEY_SPECIAL_MOVE) {
            this.commands.specialDown = event.down;
        } else {
            this.commands.summonDown = event.down;
        }
    }

    private void handle(LocalPlayer player, KeyEvent event, long time) {
        Options options = this.mc.options;
        boolean playing = this.mc.screen == null && this.mc.getOverlay() == null && !player.isSpectator();
        if (event.key == options.keyUse) {
            if (!event.down) {
                release(player, time);
            } else if (playing) {
                press(player, time);
            }
        } else if (event.key == options.keyAttack) {
            if (event.down && playing) {
                attack(player, time);
            }
        } else if (playing || !event.down) {
            // Dodge and summoned swords: SlashBlade samples these keys once per tick and misses short presses.
            if (timing()) {
                // They can start an action on the server by themselves, so it gets the current time first.
                beat(time, active());
            }
            this.commands.flush(player);
        }
    }

    private void press(LocalPlayer player, long time) {
        this.mc.options.keyUse.consumeClick();
        if (player.isUsingItem()) {
            return;
        }
        begin(player, InputMessage.PRESS, time);
        try {
            ((MinecraftInvoker) this.mc).reclient$startUseItem();
        } finally {
            finish(player);
        }
    }

    private void release(LocalPlayer player, long time) {
        if (!player.isUsingItem() || heldBlade(player) == null || player.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            this.commands.flush(player);
            return;
        }
        begin(player, InputMessage.RELEASE, time);
        try {
            this.mc.gameMode.releaseUsingItem(player);
        } finally {
            finish(player);
        }
        this.commands.flush(player);
    }

    private void attack(LocalPlayer player, long time) {
        if (this.linked && this.state != null && this.state.acceptsLeftClickCombo(player)) {
            if (!this.state.onClick()) {
                leftClickCombo(player, time);
            }
            return;
        }
        // Mining and empty swings stay with vanilla; while an item is in use vanilla drops the click.
        if (player.isUsingItem() || this.mc.hitResult == null || this.mc.hitResult.getType() != HitResult.Type.ENTITY
                || !this.mc.options.keyAttack.consumeClick()) {
            return;
        }
        begin(player, InputMessage.ATTACK, time);
        try {
            ((MinecraftInvoker) this.mc).reclient$startAttack();
        } finally {
            finish(player);
        }
    }

    /** Input buffer: windows open on whole action ticks, so the waiting click is tried once per tick. */
    private void playEarlyClick(LocalPlayer player, long time) {
        byte kind = this.early;
        if (time - this.earlyTime > this.bufferMs || !inCombo() || this.mc.screen != null) {
            this.early = NONE;
            return;
        }
        long tick = lastTick(this.start, time);
        if (tick <= this.earlyChecked) {
            return;
        }
        this.earlyChecked = tick;
        long at = Math.max(this.now, tick);
        if (!wouldProgress(player, kind)) {
            return;
        }
        this.early = NONE;
        if (kind == InputMessage.ATTACK && this.state.acceptsLeftClickCombo(player)) {
            leftClickCombo(player, at);
            return;
        }
        boolean held = player.isUsingItem();
        begin(player, kind, at);
        try {
            if (kind == InputMessage.PRESS) {
                this.mc.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            } else if (this.mc.hitResult != null && this.mc.hitResult.getType() == HitResult.Type.ENTITY) {
                ((MinecraftInvoker) this.mc).reclient$startAttack();
            }
        } finally {
            finish(player);
        }
        if (kind == InputMessage.PRESS && !held && !this.commands.useDown) {
            release(player, at);
        }
    }

    private boolean wouldProgress(LocalPlayer player, byte kind) {
        IInputState input = player.getCapability(CapabilityInputState.INPUT_STATE).orElse(null);
        if (input == null) {
            return false;
        }
        InputCommand click = kind == InputMessage.PRESS ? InputCommand.R_CLICK : InputCommand.L_CLICK;
        this.exact = true;
        input.getCommands().add(click);
        try {
            ResourceLocation next = this.state.progressCombo(player, true);
            return next != null && !next.equals(ComboStateRegistry.NONE.getId());
        } finally {
            input.getCommands().remove(click);
            this.exact = false;
        }
    }

    /** Blades with SlashBlade's own left click chain use its message instead of the vanilla attack. */
    private void leftClickCombo(LocalPlayer player, long time) {
        begin(player, InputMessage.ATTACK, time);
        try {
            report(InputMessage.ATTACK);
            NetworkManager.INSTANCE.sendToServer(new LeftClickComboMessage(this.inputCommands));
            player.getCapability(CapabilityInputState.INPUT_STATE).ifPresent(input -> {
                input.getCommands().add(InputCommand.L_CLICK);
                try {
                    this.state.progressCombo(player);
                } finally {
                    input.getCommands().remove(InputCommand.L_CLICK);
                }
            });
        } finally {
            finish(player);
        }
    }

    // One input -----------------------------------------------------------

    private void begin(LocalPlayer player, byte kind, long time) {
        if (this.linked && bind()) {
            advance(time);
            this.inputTime = this.now;
            this.baseCombo = ReClientNetwork.comboId(combo());
            this.baseAge = this.inputTime - this.start;
            this.exact = true;
        }
        if (kind != InputMessage.RELEASE) {
            this.inputCommands = this.commands.flush(player);
        }
        this.kind = kind;
        this.sent = false;
        this.followUp = false;
        this.cooling = isCooling(player);
        this.changesBefore = this.changes;
    }

    private static boolean isCooling(LocalPlayer player) {
        return player.getCooldowns().isOnCooldown(player.getMainHandItem().getItem());
    }

    /** Vanilla starts using an item without a key event of ours, for example while the key is held after a cooldown. */
    public void beginVanillaUse() {
        LocalPlayer player = this.mc.player;
        if (player != null && this.kind == NONE && managing()) {
            begin(player, InputMessage.PRESS, ClientClock.now());
        }
    }

    public void endVanillaUse() {
        if (this.kind == InputMessage.PRESS && this.mc.player != null) {
            finish(this.mc.player);
        }
    }

    /** Called right before a packet that carries an input leaves the client. */
    public void beforePacket(byte packetKind) {
        if (!timing()) {
            return;
        }
        if (this.kind == NONE) {
            // Someone else triggered the input. The server still gets a time for it.
            this.foreign = true;
            this.inputTime = this.now = Math.max(this.now, ClientClock.now());
            this.baseCombo = 0;
            this.baseAge = 0;
            this.kind = packetKind;
            this.sent = false;
            this.followUp = false;
            this.cooling = isCooling(this.mc.player);
        }
        if (this.kind == packetKind) {
            report(packetKind);
        }
    }

    public void beforePacket(Packet<?> packet) {
        if (packet instanceof ServerboundUseItemPacket use && use.getHand() == InteractionHand.MAIN_HAND) {
            beforePacket(InputMessage.PRESS);
        }
    }

    /** After the packet: closes an input that did not come through {@link #begin}. */
    public void afterPacket() {
        if (this.foreign && this.mc.player != null) {
            finish(this.mc.player);
        }
    }

    private void report(byte kind) {
        if (this.sent) {
            return;
        }
        this.sent = true;
        this.seq++;
        this.lastReport = this.inputTime;
        this.reportedRunning = true;
        if (kind == InputMessage.PRESS && this.cooling) {
            // The cooldown ends earlier on the server. There the click must not do what it did not do here.
            kind = InputMessage.IDLE_PRESS;
        } else if (kind == InputMessage.RELEASE && this.unwanted) {
            kind = InputMessage.DROP;
        }
        ReClientNetwork.sendToServer(new InputMessage(kind, this.seq, this.inputTime, this.baseCombo, this.baseAge));
    }

    private void finish(LocalPlayer player) {
        try {
            if (!this.sent || !bind()) {
                return;
            }
            this.releasedTicks = 0;
            if (this.kind == InputMessage.PRESS) {
                if (player.isUsingItem() && player.getUsedItemHand() == InteractionHand.MAIN_HAND && !holding()) {
                    this.holdStart = this.inputTime;
                    this.holdTicks = 0;
                }
            } else if (this.kind == InputMessage.RELEASE) {
                this.releasedTicks = holdTicksAt(this.inputTime);
                this.holdStart = -1;
                this.holdTicks = 0;
                if (ReClientConfig.PREDICT_SLASH_ARTS.get()) {
                    this.exact = true;
                    ResourceLocation art = chooseArt(player, this.releasedTicks);
                    if (art != null) {
                        this.state.setLastActionTime(player.level().getGameTime());
                        this.state.synchronizeComboSeq(player, art);
                    }
                }
            }
            if (this.pending.size() >= MAX_PENDING) {
                this.pending.poll();
            }
            if (this.kind != InputMessage.RELEASE) {
                boolean ignored = this.changes == this.changesBefore && !this.foreign && this.bufferMs > 0 && !this.cooling;
                this.early = ignored ? this.kind : NONE;
                this.earlyTime = this.earlyChecked = this.inputTime;
            }
            if (this.kind != InputMessage.PRESS || !this.cooling) {
                this.pending.add(new Pending(this.seq, this.kind, this.inputTime, this.inputCommands.clone(), this.releasedTicks));
            }
            ReClientNetwork.sendToServer(new ResultMessage(this.seq, ReClientNetwork.comboId(combo()), this.start, holding()));
        } finally {
            this.kind = NONE;
            this.sent = this.foreign = this.exact = false;
        }
    }

    /**
     * Which Slash Art a release leads to, or null. The same decisions as {@code ISlashBladeState#doChargeAction}
     * without its event: other mods charge costs in that event, and only the server may do that.
     */
    private ResourceLocation chooseArt(LocalPlayer player, int heldTicks) {
        if (heldTicks < Math.max(3, this.minArtHoldTicks) || !SlashArtRules.available(player, this.state)) {
            return null;
        }
        return SlashArtRules.choose(player, this.state, heldTicks);
    }

    // Running time --------------------------------------------------------

    /** Lets everything happen that is due by {@code to}: held item ticks and the ends of combo states. */
    private void advance(long to) {
        boolean outer = this.exact;
        this.exact = true;
        long end = Math.max(this.now, to);
        try {
            while (this.state != null) {
                long timeout = Math.max(nextTimeout(), this.retryTimeout);
                long hold = nextHoldTick();
                long next = Math.min(timeout, hold);
                if (next > to) {
                    break;
                }
                this.now = next;
                int before = this.changes;
                if (hold == next) {
                    playHoldTick();
                }
                if (timeout == next && this.changes == before && this.state != null) {
                    endState();
                }
            }
        } finally {
            this.now = end;
            this.exact = outer;
        }
    }

    private void playHoldTick() {
        LocalPlayer player = this.mc.player;
        this.holdTicks++;
        if (!player.isUsingItem()) {
            this.holdStart = -1;
            this.holdTicks = 0;
            return;
        }
        this.exact = false;
        this.inHoldTick = true;
        try {
            ((LivingEntityInvoker) player).reclient$updateUsingItem(player.getUseItem());
        } finally {
            this.inHoldTick = false;
            this.exact = true;
        }
    }

    private void endState() {
        int before = this.changes;
        ComboState combo = lookup(this.state.getComboSeq());
        long shown = this.ticks - this.startTick + 1L;
        this.shownAfterTimeout = combo == null ? 0
                : (int) Math.max(0, Math.floorDiv(shown * TICK_MS - combo.getTimeoutMS(), (long) TICK_MS));
        try {
            this.state.resolvCurrentComboState(this.mc.player);
        } finally {
            this.shownAfterTimeout = -1;
        }
        if (this.changes == before) {
            // Another mod refused the change. Ask again one tick later, like the entity tick would.
            this.retryTimeout = this.now + TICK_MS;
        }
    }

    /** True when the entity tick must leave the held item alone because {@link #advance} plays its ticks. */
    public boolean ownsHold() {
        return holding() && !this.inHoldTick && timing();
    }

    /**
     * SlashBlade's once-per-tick call for the blade in hand. It stays once per client tick, because it also moves the
     * player and poses the model; only a state that has ended in the meantime is replaced by the current one.
     */
    public boolean onBladeTick(ComboState called) {
        if (this.redirecting || !timing()) {
            return false;
        }
        advance(ClientClock.now());
        ComboState current = lookup(combo());
        if (current == null || current == called) {
            return false;
        }
        this.redirecting = true;
        try {
            current.tickAction(this.mc.player);
        } finally {
            this.redirecting = false;
        }
        return true;
    }

    /** One report per action tick while something runs, so the server can follow; a slow one otherwise. */
    private void report(long time) {
        boolean running = active();
        if (running) {
            long tick = Math.max(inCombo() ? lastTick(this.start, time) : 0, holding() ? lastTick(this.holdStart, time) : 0);
            if (tick <= this.lastReport && this.reportedRunning) {
                return;
            }
        } else if (!this.reportedRunning && time - this.lastReport < IDLE_BEAT_MS && !this.wasPaused) {
            return;
        }
        beat(time, running);
    }

    private void beat(long time, boolean running) {
        this.lastReport = Math.max(this.lastReport, time);
        this.reportedRunning = running;
        this.wasPaused = false;
        ReClientNetwork.sendToServer(new BeatMessage(time, running));
    }

    private static long lastTick(long from, long time) {
        return from + Math.floorDiv(time - from, (long) TICK_MS) * TICK_MS;
    }

    // Corrections ---------------------------------------------------------

    public void onSync(SyncMessage message) {
        LocalPlayer player = this.mc.player;
        if (!this.linked || player == null || !bind() || message.slot() != player.getInventory().selected) {
            return;
        }
        while (!this.pending.isEmpty() && this.pending.peek().seq <= message.seq()) {
            this.pending.poll();
        }
        ResourceLocation combo = ReClientNetwork.comboName(message.combo());
        boolean sameCombo = combo.equals(combo());
        if (this.pending.isEmpty()) {
            if (sameCombo && holding() == message.holding()
                    && (!inCombo() || Math.abs(this.start - message.start()) <= START_TOLERANCE_MS)) {
                this.start = message.start();
                return;
            }
            if (this.followUp && combo.equals(this.previous) && Math.abs(this.previousStart - message.start()) <= START_TOLERANCE_MS) {
                // The client is already one step further on the same path; the server reports that step next.
                return;
            }
        }
        adopt(player, combo, message);
    }

    private void adopt(LocalPlayer player, ResourceLocation combo, SyncMessage message) {
        ResourceLocation shown = combo();
        long shownStart = this.start;
        long time = Math.max(this.now, ClientClock.now());
        List<Pending> replay = new ArrayList<>(this.pending);
        this.exact = true;
        try {
            place(player, combo, message.start());
            for (Pending input : replay) {
                expire(player, input.time);
                this.now = input.time;
                replay(player, input);
            }
            expire(player, time);
            this.now = time;
        } finally {
            this.exact = false;
        }
        if (replay.isEmpty()) {
            syncHold(player, message.holding());
        }
        this.followUp = false;
        long at = this.start;
        ResourceLocation result = combo();
        int age = (int) Math.min(100_000, Math.max(0, (this.now - at) / TICK_MS));
        if (!result.equals(shown) || inCombo() && Math.abs(at - shownStart) > START_TOLERANCE_MS) {
            // Shows the corrected action from where it is by now.
            MinecraftForge.EVENT_BUS.post(new BladeMotionEvent(player, result, player.level().getGameTime() - age));
            this.state.setComboSeq(result);
            this.start = at;
        }
        this.startTick = this.ticks - age;
        this.retryTimeout = 0;
        this.lastReport = Math.min(this.lastReport, this.now - TICK_MS);
    }

    /** Sets the blade's state without any side effect. */
    private void place(LocalPlayer player, ResourceLocation combo, long start) {
        this.state.setComboSeq(combo);
        this.state.setLastActionTime(player.level().getGameTime());
        player.getPersistentData().remove(ComboState.LAST_PROCESSED_TICK_KEY);
        this.start = start;
    }

    private void expire(LocalPlayer player, long to) {
        while (inCombo() && nextTimeout() <= to) {
            long end = nextTimeout();
            ComboState combo = lookup(this.state.getComboSeq());
            place(player, combo.getNextOfTimeout(player), end);
        }
    }

    /** Judges an input again on top of the corrected state, without executing it a second time. */
    private void replay(LocalPlayer player, Pending input) {
        if (input.kind == InputMessage.RELEASE) {
            ResourceLocation art = chooseArt(player, input.holdTicks);
            if (art != null) {
                place(player, art, input.time);
            }
            return;
        }
        IInputState state = player.getCapability(CapabilityInputState.INPUT_STATE).orElse(null);
        if (state == null) {
            return;
        }
        EnumSet<InputCommand> before = state.getCommands().clone();
        try {
            state.getCommands().clear();
            state.getCommands().addAll(input.commands);
            state.getCommands().add(input.kind == InputMessage.PRESS ? InputCommand.R_CLICK : InputCommand.L_CLICK);
            ResourceLocation next = this.state.progressCombo(player, true);
            if (next != null && !next.equals(ComboStateRegistry.NONE.getId())) {
                place(player, next, input.time);
            }
        } finally {
            state.getCommands().clear();
            state.getCommands().addAll(before);
        }
    }

    private void syncHold(LocalPlayer player, boolean serverHolds) {
        if (serverHolds == holding()) {
            return;
        }
        if (!serverHolds) {
            this.holdStart = -1;
            this.holdTicks = 0;
            player.stopUsingItem();
        } else if (this.commands.useDown) {
            player.startUsingItem(InteractionHand.MAIN_HAND);
            this.holdStart = this.now;
            this.holdTicks = 0;
        } else {
            // The server started a use the client refused: end it, like vanilla does when the key is up.
            player.startUsingItem(InteractionHand.MAIN_HAND);
            this.unwanted = true;
            try {
                release(player, this.now);
            } finally {
                this.unwanted = false;
            }
        }
    }

    // Ticks ---------------------------------------------------------------

    void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.START) {
            if (!this.mc.isPaused()) {
                this.ticks++;
            }
            if (this.linked && this.mc.player != null) {
                bind();
            }
        } else {
            this.commands.onTickEnd(event);
        }
    }

    /** The server replaced the stack in the hand with a fresh copy; the copy carries the server's older state. */
    public void onStacksReplaced() {
        if (this.linked && this.mc.player != null) {
            bind();
        }
    }
}
