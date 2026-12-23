package com.tonywww.reclient_testbed.reclient;

import com.mojang.authlib.GameProfile;
import com.tonywww.reclient_testbed.TestbedMod;
import com.tonywww.slashbladereclient.HookStatus;
import com.tonywww.slashbladereclient.net.InputMessage;
import com.tonywww.slashbladereclient.net.ReClientNetwork;
import com.tonywww.slashbladereclient.net.ResultMessage;
import com.tonywww.slashbladereclient.net.SlashMessage;
import com.tonywww.slashbladereclient.server.ServerSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.ChannelPromise;
import io.netty.channel.embedded.EmbeddedChannel;
import io.netty.util.ReferenceCountUtil;
import mods.flammpfeil.slashblade.SlashBlade;
import mods.flammpfeil.slashblade.capability.inputstate.CapabilityInputState;
import mods.flammpfeil.slashblade.capability.slashblade.ISlashBladeState;
import mods.flammpfeil.slashblade.event.handler.FallHandler;
import mods.flammpfeil.slashblade.event.handler.InputCommandEvent;
import mods.flammpfeil.slashblade.item.ItemSlashBlade;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.util.AttackManager;
import mods.flammpfeil.slashblade.util.InputCommand;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;

/** The server half on a dedicated server, without a client: reports are made up here, the vanilla handlers are real. */
@GameTestHolder(TestbedMod.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SessionGameTests {
    private static final String EMPTY = "empty";

    private SessionGameTests() {
    }

    /** Nobody reads what the server sends, except which slashes it announces. */
    private static final class Discard extends ChannelOutboundHandlerAdapter {
        /** Position of the message in ReClientNetwork. */
        private static final int SLASH = 6;
        final List<SlashMessage> slashes = new ArrayList<>();

        @Override
        public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
            if (message instanceof ClientboundCustomPayloadPacket packet && packet.getIdentifier().getNamespace().equals("slashblade_reclient")) {
                FriendlyByteBuf data = packet.getData();
                if (data.readUnsignedByte() == SLASH) {
                    this.slashes.add(new SlashMessage(data.readVarInt(), data.readVarInt(), data.readVarLong(), data.readVarInt(), data.readFloat()));
                }
            }
            ReferenceCountUtil.release(message);
            promise.setSuccess();
        }
    }

    /** One player with a blade whose client reports whatever the test says. */
    private static final class Client {
        final GameTestHelper helper;
        final ServerPlayer player;
        final ServerSession session;
        final Discard sent = new Discard();
        int seq;

        Client(GameTestHelper helper, long time) {
            this.helper = helper;
            var server = helper.getLevel().getServer();
            Connection connection = new Connection(PacketFlow.SERVERBOUND);
            new EmbeddedChannel(this.sent, connection);
            this.player = new ServerPlayer(server, helper.getLevel(), new GameProfile(UUID.randomUUID(), "client" + System.nanoTime() % 100000));
            server.getPlayerList().placeNewPlayer(connection, this.player);
            this.player.moveTo(helper.absolutePos(BlockPos.ZERO), 0, 0);
            this.player.setNoGravity(true);
            this.player.setOnGround(true);
            ItemStack blade = SlashBlade.getSlashBladeDefinitionRegistry(helper.getLevel())
                    .get(new ResourceLocation("slashblade", "yamato")).getBlade();
            this.player.getInventory().selected = 0;
            this.player.getInventory().setItem(0, blade);
            this.session = ServerSessions.open(this.player);
            this.session.begin(time, System.nanoTime(), true);
        }

        /** On the ground, with room behind. Returns the place. */
        Vec3 stand() {
            // The structure block of the test is the first piece of the floor.
            BlockPos feet = this.helper.absolutePos(BlockPos.ZERO).above();
            for (int i = 1; i <= 4; i++) {
                this.helper.getLevel().setBlockAndUpdate(feet.offset(0, -1, -i), Blocks.STONE.defaultBlockState());
            }
            this.player.connection.handleAcceptTeleportPacket(new ServerboundAcceptTeleportationPacket(1));
            this.player.moveTo(Vec3.atBottomCenterOf(feet));
            this.player.connection.tick();
            this.player.setOnGround(true);
            return this.player.position();
        }

        void press(long time) {
            report(InputMessage.PRESS, time);
            this.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, this.seq));
            result();
        }

        void release(long time) {
            report(InputMessage.RELEASE, time);
            this.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
            result();
        }

        private void report(byte kind, long time) {
            this.session.onInput(new InputMessage(kind, ++this.seq, time, 0, 0), System.nanoTime());
        }

        private void result() {
            result(this.session.start());
        }

        private void result(long start) {
            this.session.onResult(new ResultMessage(this.seq, ReClientNetwork.comboId(combo()), start, this.player.isUsingItem()));
        }

        void ticks(int count) {
            for (int i = 0; i < count; i++) {
                this.player.doTick();
                this.player.setOnGround(true);
            }
        }

        ISlashBladeState blade() {
            return this.player.getMainHandItem().getCapability(ItemSlashBlade.BLADESTATE).orElseThrow(IllegalStateException::new);
        }

        ResourceLocation combo() {
            return blade().getComboSeq();
        }

        void expect(String when, String combo) {
            if (!combo().equals(new ResourceLocation("slashblade", combo))) {
                this.helper.fail(when + ": expected " + combo + ", got " + combo().getPath() + " (time " + this.session.now()
                        + ", " + this.session.stats.ticks + " blade ticks, " + this.session.stats.steps + " steps)");
            }
        }

        /** What the server has announced since the last call: combo state, its start and the number of the slash. */
        void expectSlashes(String when, String... expected) {
            List<String> announced = new ArrayList<>();
            for (SlashMessage slash : this.sent.slashes) {
                announced.add(ReClientNetwork.comboName(slash.combo()).getPath() + "@" + slash.start() + "#" + slash.index() + ":" + (int) slash.roll());
            }
            this.sent.slashes.clear();
            if (!announced.equals(List.of(expected))) {
                this.helper.fail(when + ": expected " + List.of(expected) + ", got " + announced);
            }
        }

        void done() {
            this.player.getServer().getPlayerList().remove(this.player);
            this.helper.succeed();
        }
    }

    @GameTest(template = EMPTY)
    public static void hooksAreInPlace(GameTestHelper helper) {
        if (!HookStatus.ok()) {
            helper.fail("a hook is missing on the dedicated server");
        }
        helper.succeed();
    }

    /** All clicks arrive in one server tick, as after a freeze. Only the reported times count. */
    @GameTest(template = EMPTY)
    public static void lateClicksPlayTheirOwnCombo(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.expect("first click", "combo_a1");
        c.release(1080);
        c.press(1240);
        c.expect("second click", "combo_a2");
        c.release(1310);
        c.press(1370);
        c.expect("too early", "combo_a2");
        c.release(1430);
        c.press(1940);
        c.expect("third click in the Combo C window", "combo_c");
        c.done();
    }

    /** The button was down for 70 ms, but twenty server ticks pass in between. */
    @GameTest(template = EMPTY, timeoutTicks = 60)
    public static void aTapStaysATap(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        helper.runAfterDelay(8, () -> {
            c.release(1080);
            c.expect("after the release", "combo_a1");
            c.done();
        });
    }

    /** A bad connection delivers the packets of one input in different ticks. */
    @GameTest(template = EMPTY)
    public static void aSplitInputWaitsForItsRest(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.report(InputMessage.PRESS, 1010);
        c.ticks(3);
        c.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, c.seq));
        c.ticks(3);
        c.result();
        c.expect("after the press", "combo_a1");
        c.report(InputMessage.RELEASE, 1080);
        c.ticks(3);
        if (!c.session.holding() || c.player.getTicksUsingItem() != 1) {
            helper.fail("held for " + c.player.getTicksUsingItem() + " ticks instead of 1");
        }
        c.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        c.result();
        c.expect("after the release", "combo_a1");
        if (c.session.stats.corrected + c.session.stats.pushed > 0) {
            helper.fail("the client was corrected without a reason: " + c.session.stats);
        }
        c.done();
    }

    /** The connection hangs between press and release for so long that the server has gone on by itself. */
    @GameTest(template = EMPTY, timeoutTicks = Integer.MAX_VALUE)
    public static void aTapStaysATapAfterAnOutage(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        waitSilently(c, 0, System.nanoTime(), 50, () -> {
            if (c.player.getTicksUsingItem() < 9) {
                helper.fail("the server did not go on by itself: " + c.player.getTicksUsingItem() + " ticks held");
            }
            c.release(1080);
            c.expect("after the release", "none");
            // The clicks made during the outage follow each other as they were made.
            c.press(1240);
            c.expect("first click after the outage", "combo_a1");
            c.release(1300);
            c.press(1470);
            c.expect("second click after the outage", "combo_a2");
            c.done();
        });
    }

    /** The server has gone on just far enough to end the first slash by itself. The clicks that follow are older than that. */
    @GameTest(template = EMPTY, timeoutTicks = Integer.MAX_VALUE)
    public static void lateClicksContinueAnActionThatHasMovedOn(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.release(1064);
        c.session.onBeat(1110, true, System.nanoTime());
        waitUntil(c, () -> c.combo().getPath().equals("combo_a1_end"), () -> {
            c.ticks(1);
            c.session.onBeat(1160, true, System.nanoTime());
            c.session.onBeat(1210, true, System.nanoTime());
            c.press(1235);
            c.expect("second click", "combo_a2");
            c.release(1293);
            c.press(1448);
            c.expect("third click", "combo_a3");
            c.release(1510);
            c.press(1851);
            c.expect("fourth click", "combo_a4");
            c.done();
        });
    }

    /** The same, but the connection hangs in the middle of the second click. */
    @GameTest(template = EMPTY, timeoutTicks = Integer.MAX_VALUE)
    public static void aClickSplitByAnOutageKeepsItsTime(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.release(1064);
        c.report(InputMessage.PRESS, 1235);
        waitUntil(c, () -> c.combo().getPath().equals("combo_a1_end"), () -> {
            c.ticks(1);
            c.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, c.seq));
            c.result(1235);
            c.expect("second click", "combo_a2");
            c.expectSlashes("both clicks", "combo_a1@1010#0:-10", "combo_a2@1235#0:170");
            c.release(1293);
            c.press(1448);
            c.expect("third click", "combo_a3");
            if (c.session.stats.corrected > 0) {
                helper.fail("the client was corrected without a reason: " + c.session.stats);
            }
            c.done();
        });
    }

    /** The client shows the slashes of the motion by itself. It has to be able to tell which ones the server means. */
    @GameTest(template = EMPTY)
    public static void slashesOfTheMotionAreAnnounced(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.release(1064);
        c.press(1240);
        c.release(1300);
        c.expectSlashes("two clicks", "combo_a1@1010#0:-10", "combo_a2@1240#0:170");
        c.press(1448);
        c.release(1510);
        // No server tick passes in between: where the player is now fits the time that is reported.
        c.session.onBeat(1540, true, System.nanoTime());
        c.expectSlashes("before the first slash of the third click");
        c.session.onBeat(1560, true, System.nanoTime());
        AttackManager.doSlash(c.player, 45);
        c.expectSlashes("the first slash, and one that is not part of the motion", "combo_a3@1448#0:-61");
        c.session.onBeat(1760, true, System.nanoTime());
        c.expectSlashes("the second slash", "combo_a3@1448#1:138");
        c.done();
    }

    /** A dodge moves the player here first. The position the client sent before it knew must not take that back. */
    @GameTest(template = EMPTY)
    public static void aDodgeIsNoWrongMove(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        Vec3 place = c.stand();
        c.player.getCapability(CapabilityInputState.INPUT_STATE).ifPresent(state -> InputCommandEvent.onInputChange(c.player, state,
                EnumSet.noneOf(InputCommand.class), EnumSet.of(InputCommand.BACK, InputCommand.SPRINT)));
        if (c.player.position().distanceTo(place) < 2) {
            helper.fail("there was no dodge: " + place + " -> " + c.player.position());
        }
        c.player.connection.handleMovePlayer(new ServerboundMovePlayerPacket.Pos(place.x, place.y, place.z, true));
        if (c.player.position().distanceTo(place) > 0.01 || !c.player.onGround()) {
            helper.fail("the client was not believed: " + c.player.position() + ", on ground " + c.player.onGround());
        }
        c.press(1010);
        c.expect("click right after the dodge", "combo_a1");
        c.done();
    }

    /** This Slash Art pushes the player back, on both sides. Only the client's word counts for the place. */
    @GameTest(template = EMPTY)
    public static void aPushLeavesThePlaceToTheClient(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        Vec3 place = c.stand();
        c.press(1010);
        c.release(1010 + 820);
        c.expect("after the release", "judgement_cut");
        for (int i = 1; i <= 4; i++) {
            c.session.onBeat(1830 + 50 * i, true, System.nanoTime());
        }
        if (!c.player.position().equals(place) || !c.player.onGround()) {
            helper.fail("moved to " + c.player.position() + " from " + place + ", on ground " + c.player.onGround());
        }
        c.done();
    }

    /** The server starts an aerial move. The client has not heard of it yet, and says that it is on the ground. */
    @GameTest(template = EMPTY)
    public static void standingIsNoLanding(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.release(1064);
        c.blade().updateComboSeq(c.player, ComboStateRegistry.RISING_STAR.getId());
        FallHandler.resetState(c.player);
        c.expect("before the take-off", "rising_star");
        Vec3 ground = c.player.position();
        c.player.setPos(ground.add(0, 1, 0));
        c.session.onBeat(1200, true, System.nanoTime());
        c.player.setPos(ground);
        FallHandler.resetState(c.player);
        c.expect("after the landing", "rising_star_end");
        c.done();
    }

    /** For the client the blade was still cooling down, so its click did nothing. */
    @GameTest(template = EMPTY)
    public static void aClickTheClientIgnoredDoesNothing(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.report(InputMessage.IDLE_PRESS, 1010);
        c.player.connection.handleUseItem(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, c.seq));
        c.result();
        c.expect("after the ignored click", "none");
        if (c.player.isUsingItem() || c.session.stats.corrected > 0) {
            helper.fail("the click did something: " + c.session.stats);
        }
        c.press(1130);
        c.expect("after the next click", "combo_a1");
        c.done();
    }

    /** The client ends a use it never started. That takes a round trip, but it is no charge. */
    @GameTest(template = EMPTY)
    public static void anUnwantedUseIsNoCharge(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.report(InputMessage.DROP, 1010 + 480);
        c.player.connection.handlePlayerAction(new ServerboundPlayerActionPacket(
                ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, BlockPos.ZERO, Direction.DOWN));
        c.result();
        c.expect("after the release", "combo_a1_end");
        c.done();
    }

    @GameTest(template = EMPTY)
    public static void aLongHoldReleasesASlashArt(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.release(1010 + 480);
        if (c.combo().getPath().startsWith("combo_") || c.combo().equals(ComboStateRegistry.NONE.getId())) {
            helper.fail("no Slash Art after 480 ms, but " + c.combo());
        }
        c.done();
    }

    /** A clock that runs ahead of real time only gets the jitter allowance, however many reports claim it. */
    @GameTest(template = EMPTY)
    public static void timeCannotBeInvented(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        for (int i = 0; i < 5000; i++) {
            c.session.onBeat(600_000, true, System.nanoTime());
        }
        c.release(600_000);
        if (c.session.now() > 1000 + 2500 || c.session.stats.clamped == 0) {
            helper.fail("accepted a jump to " + c.session.now());
        }
        c.done();
    }

    /** The client says nothing any more: the action still ends. Game tests do not tick at 20 TPS, so this paces itself. */
    @GameTest(template = EMPTY, timeoutTicks = Integer.MAX_VALUE)
    public static void aSilentClientDoesNotFreezeTheAction(GameTestHelper helper) {
        Client c = new Client(helper, 1000);
        c.press(1010);
        c.release(1060);
        c.ticks(3);
        c.expect("still waiting for the client", "combo_a1");
        waitSilently(c, 0, System.nanoTime(), 100, () -> {
            c.expect("after 5 seconds", "none");
            c.done();
        });
    }

    private static void waitUntil(Client c, BooleanSupplier reached, Runnable then) {
        waitSilently(c, 0, System.nanoTime(), 1, () -> {
            if (reached.getAsBoolean()) {
                then.run();
            } else {
                waitUntil(c, reached, then);
            }
        });
    }

    /** Ticks the player 20 times per second, without any message from the client. */
    private static void waitSilently(Client c, int ticks, long last, int until, Runnable then) {
        c.helper.runAfterDelay(1, () -> {
            long now = System.nanoTime();
            if (now - last < 50_000_000L) {
                waitSilently(c, ticks, last, until, then);
            } else if (ticks == until) {
                then.run();
            } else {
                c.ticks(1);
                waitSilently(c, ticks + 1, now, until, then);
            }
        });
    }
}
