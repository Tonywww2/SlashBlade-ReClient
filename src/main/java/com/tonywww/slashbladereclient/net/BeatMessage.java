package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/** Client to server: "nothing else happened up to this time". Sent for every action tick while something runs. */
public record BeatMessage(long time, boolean running) {
    static void encode(BeatMessage m, FriendlyByteBuf buf) {
        buf.writeVarLong(m.time << 1 | (m.running ? 1 : 0));
    }

    static BeatMessage decode(FriendlyByteBuf buf) {
        long packed = buf.readVarLong();
        return new BeatMessage(packed >>> 1, (packed & 1) != 0);
    }
}
