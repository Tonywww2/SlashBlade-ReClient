package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/** Opens a session. The client sends its clock; the server answers with the rules the client has to share. */
public record HelloMessage(long time, int minArtHoldTicks, int inputBufferMs) {
    static void encode(HelloMessage m, FriendlyByteBuf buf) {
        buf.writeVarLong(m.time);
        buf.writeVarInt(m.minArtHoldTicks);
        buf.writeVarInt(m.inputBufferMs);
    }

    static HelloMessage decode(FriendlyByteBuf buf) {
        return new HelloMessage(buf.readVarLong(), buf.readVarInt(), buf.readVarInt());
    }
}
