package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/** Server to client: how fast action time runs, in percent of real time. Only used when windows follow the TPS. */
public record RateMessage(int percent) {
    static void encode(RateMessage m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.percent);
    }

    static RateMessage decode(FriendlyByteBuf buf) {
        return new RateMessage(buf.readVarInt());
    }
}
