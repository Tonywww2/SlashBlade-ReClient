package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client, right before a slash of the player's own motion appears. The client has usually shown it already.
 *
 * @param entity id of the slash
 * @param combo  combo state that made it
 * @param start  when that state began, in client milliseconds
 * @param index  how many slashes the state had made before
 * @param roll   angle of the slash; some moves pick it at random on each side
 */
public record SlashMessage(int entity, int combo, long start, int index, float roll) {
    static void encode(SlashMessage m, FriendlyByteBuf buf) {
        buf.writeVarInt(m.entity);
        buf.writeVarInt(m.combo);
        buf.writeVarLong(m.start);
        buf.writeVarInt(m.index);
        buf.writeFloat(m.roll);
    }

    static SlashMessage decode(FriendlyByteBuf buf) {
        return new SlashMessage(buf.readVarInt(), buf.readVarInt(), buf.readVarLong(), buf.readVarInt(), buf.readFloat());
    }
}
