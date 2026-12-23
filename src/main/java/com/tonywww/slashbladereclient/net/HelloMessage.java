package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Opens a session. The client sends its clock; the server answers with the rules the client has to share.
 *
 * @param slashes the client wants to show slashes by itself, and the server will say which ones they are. Missing in
 *                version 0.2.0, which ignores what it does not know, so both versions still work together.
 */
public record HelloMessage(long time, int minArtHoldTicks, int inputBufferMs, boolean slashes) {
    static void encode(HelloMessage m, FriendlyByteBuf buf) {
        buf.writeVarLong(m.time);
        buf.writeVarInt(m.minArtHoldTicks);
        buf.writeVarInt(m.inputBufferMs);
        buf.writeBoolean(m.slashes);
    }

    static HelloMessage decode(FriendlyByteBuf buf) {
        return new HelloMessage(buf.readVarLong(), buf.readVarInt(), buf.readVarInt(), buf.isReadable() && buf.readBoolean());
    }
}
