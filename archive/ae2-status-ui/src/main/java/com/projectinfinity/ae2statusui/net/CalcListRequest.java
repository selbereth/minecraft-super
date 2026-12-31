package com.projectinfinity.ae2statusui.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: "which crafting calculations are running?", from the Calculating screen.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record CalcListRequest() {
    public void write(FriendlyByteBuf buf) {
    }

    public static CalcListRequest read(FriendlyByteBuf buf) {
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new CalcListRequest();
    }
}
