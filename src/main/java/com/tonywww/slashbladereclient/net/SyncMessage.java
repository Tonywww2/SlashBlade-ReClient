package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client, only when the two sides differ or the server changed the combo by itself.
 *
 * @param seq     last input the server had processed
 * @param slot    hotbar slot of the blade this is about
 * @param combo   combo state id on the server
 * @param start   when that state began, in client milliseconds
 * @param holding whether the server sees the item in use
 */
public record SyncMessage(int seq, int slot, int combo, long start, boolean holding) {
    static void encode(SyncMessage m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.seq);
        buf.writeByte(m.slot);
        buf.writeVarInt(m.combo);
        buf.writeVarLong(m.start);
        buf.writeBoolean(m.holding);
    }

    static SyncMessage decode(FriendlyByteBuf buf) {
        return new SyncMessage(buf.readVarInt(), buf.readByte(), buf.readVarInt(), buf.readVarLong(), buf.readBoolean());
    }
}
