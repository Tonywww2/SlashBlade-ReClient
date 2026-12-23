package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/** Client to server, right after the packet of an input: what the client decided and already shows. */
public record ResultMessage(int seq, int combo, long start, boolean holding) {
    static void encode(ResultMessage m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.seq);
        buf.writeVarInt(m.combo);
        buf.writeVarLong(m.start);
        buf.writeBoolean(m.holding);
    }

    static ResultMessage decode(FriendlyByteBuf buf) {
        return new ResultMessage(buf.readVarInt(), buf.readVarInt(), buf.readVarLong(), buf.readBoolean());
    }
}
