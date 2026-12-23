package com.tonywww.slashbladereclient.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server, right before the vanilla (or SlashBlade) packet of an input: when the button really moved, and
 * which combo state the client was in at that moment.
 *
 * @param time     client milliseconds
 * @param combo    combo state id before the input
 * @param comboAge how long the client had been in that state
 */
public record InputMessage(byte kind, int seq, long time, int combo, long comboAge) {
    public static final byte PRESS = 0;
    public static final byte RELEASE = 1;
    public static final byte ATTACK = 2;
    /** A press the client did not act on, because the blade was still cooling down there. */
    public static final byte IDLE_PRESS = 3;
    /** Ends a use the client never wanted, so it counts as a tap. */
    public static final byte DROP = 4;

    static void encode(InputMessage m, FriendlyByteBuf buf) {
        buf.writeByte(m.kind);
        buf.writeVarInt(m.seq);
        buf.writeVarLong(m.time);
        buf.writeVarInt(m.combo);
        buf.writeVarLong(m.comboAge);
    }

    static InputMessage decode(FriendlyByteBuf buf) {
        return new InputMessage(buf.readByte(), buf.readVarInt(), buf.readVarLong(), buf.readVarInt(), buf.readVarLong());
    }
}
