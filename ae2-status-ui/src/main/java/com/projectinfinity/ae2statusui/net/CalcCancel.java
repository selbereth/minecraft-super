package com.projectinfinity.ae2statusui.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: cancel the crafting calculation with this id (an id from {@link CalcListReply}).
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record CalcCancel(long id) {
    public void write(FriendlyByteBuf buf) {
        buf.writeVarLong(id);
    }

    public static CalcCancel read(FriendlyByteBuf buf) {
        CalcCancel c = new CalcCancel(buf.readVarLong());
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return c;
    }
}
