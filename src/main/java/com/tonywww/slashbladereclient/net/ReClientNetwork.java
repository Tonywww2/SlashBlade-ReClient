package com.tonywww.slashbladereclient.net;

import com.tonywww.slashbladereclient.HookStatus;
import com.tonywww.slashbladereclient.ReClientConfig;
import com.tonywww.slashbladereclient.SlashBladeReClient;
import com.tonywww.slashbladereclient.client.ClientSession;
import com.tonywww.slashbladereclient.server.ServerSession;
import com.tonywww.slashbladereclient.server.ServerSessions;
import com.tonywww.slashbladereclient.server.TickRate;
import mods.flammpfeil.slashblade.registry.ComboStateRegistry;
import mods.flammpfeil.slashblade.registry.combo.ComboState;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;
import net.minecraftforge.registries.ForgeRegistry;

import java.util.function.BiConsumer;
import java.util.function.Supplier;

public final class ReClientNetwork {
    /** Part of the channel name, so two different protocols simply do not see each other. */
    private static final String PROTOCOL = "1";

    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(SlashBladeReClient.MOD_ID, "v" + PROTOCOL), () -> PROTOCOL, v -> true, v -> true);

    private ReClientNetwork() {
    }

    public static void register() {
        int id = 0;
        CHANNEL.messageBuilder(HelloMessage.class, id++)
                .encoder(HelloMessage::encode).decoder(HelloMessage::decode)
                .consumerNetworkThread((HelloMessage m, Supplier<NetworkEvent.Context> c) -> {
                    if (c.get().getDirection() == NetworkDirection.PLAY_TO_SERVER) {
                        onServer(c, (player, arrival) -> {
                            // Once per connection: every new session starts with a full time credit.
                            if (!HookStatus.ok() || !ReClientConfig.ACCEPT_CLIENTS.get() || ServerSessions.get(player) != null) {
                                return;
                            }
                            boolean slashes = m.slashes() && HookStatus.slashes();
                            ServerSessions.open(player).begin(m.time(), arrival, slashes);
                            sendTo(player, new HelloMessage(m.time(), ReClientConfig.MIN_ART_HOLD_TICKS.get(),
                                    ReClientConfig.INPUT_BUFFER_MS.get(), slashes));
                            sendTo(player, new RateMessage(TickRate.percent()));
                        });
                    } else {
                        onClient(c, () -> ClientSession.get().onHello(m));
                    }
                }).add();
        toServer(id++, InputMessage.class, InputMessage::encode, InputMessage::decode, ServerSession::onInput);
        toServer(id++, ResultMessage.class, ResultMessage::encode, ResultMessage::decode, (s, m, a) -> s.onResult(m));
        toServer(id++, BeatMessage.class, BeatMessage::encode, BeatMessage::decode,
                (s, m, a) -> s.onBeat(m.time(), m.running(), a));
        CHANNEL.messageBuilder(SyncMessage.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SyncMessage::encode).decoder(SyncMessage::decode)
                .consumerNetworkThread((SyncMessage m, Supplier<NetworkEvent.Context> c) -> onClient(c, () -> ClientSession.get().onSync(m)))
                .add();
        CHANNEL.messageBuilder(RateMessage.class, id++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RateMessage::encode).decoder(RateMessage::decode)
                .consumerNetworkThread((RateMessage m, Supplier<NetworkEvent.Context> c) -> onClient(c, () -> ClientSession.get().onRate(m)))
                .add();
        CHANNEL.messageBuilder(SlashMessage.class, id, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(SlashMessage::encode).decoder(SlashMessage::decode)
                .consumerNetworkThread((SlashMessage m, Supplier<NetworkEvent.Context> c) -> onClient(c, () -> ClientSession.get().onSlash(m)))
                .add();
    }

    @FunctionalInterface
    private interface SessionConsumer<T> {
        void accept(ServerSession session, T message, long arrivalNanos);
    }

    private static <T> void toServer(int id, Class<T> type, BiConsumer<T, net.minecraft.network.FriendlyByteBuf> encoder,
                                     java.util.function.Function<net.minecraft.network.FriendlyByteBuf, T> decoder,
                                     SessionConsumer<T> consumer) {
        CHANNEL.messageBuilder(type, id, NetworkDirection.PLAY_TO_SERVER).encoder(encoder).decoder(decoder)
                .consumerNetworkThread((T m, Supplier<NetworkEvent.Context> c) -> onServer(c, (player, arrival) -> {
                    ServerSession session = ServerSessions.get(player);
                    if (session != null) {
                        consumer.accept(session, m, arrival);
                    }
                })).add();
    }

    @FunctionalInterface
    private interface Arrival {
        void accept(ServerPlayer player, long nanos);
    }

    /**
     * The arrival time is taken on the network thread: a stalled server tick must not make a packet look late. The
     * work itself goes through the same queue as vanilla packets and so keeps its place between them.
     */
    private static void onServer(Supplier<NetworkEvent.Context> context, Arrival work) {
        long arrival = System.nanoTime();
        NetworkEvent.Context c = context.get();
        c.enqueueWork(() -> {
            ServerPlayer player = c.getSender();
            if (player != null) {
                work.accept(player, arrival);
            }
        });
        c.setPacketHandled(true);
    }

    private static void onClient(Supplier<NetworkEvent.Context> context, Runnable work) {
        context.get().enqueueWork(work);
        context.get().setPacketHandled(true);
    }

    public static boolean isPresent(Connection connection) {
        return CHANNEL.isRemotePresent(connection);
    }

    public static void sendToServer(Object message) {
        CHANNEL.sendToServer(message);
    }

    public static void sendTo(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }

    // Combo states on the wire: Forge keeps registry ids equal on both sides of a connection ----

    private static ForgeRegistry<ComboState> combos() {
        return (ForgeRegistry<ComboState>) ComboStateRegistry.REGISTRY.get();
    }

    public static int comboId(ResourceLocation combo) {
        return combos().getID(combo) + 1;
    }

    public static ResourceLocation comboName(int id) {
        ComboState combo = id > 0 ? combos().getValue(id - 1) : null;
        ResourceLocation name = combo == null ? null : combos().getKey(combo);
        return name == null ? ComboStateRegistry.NONE.getId() : name;
    }
}
