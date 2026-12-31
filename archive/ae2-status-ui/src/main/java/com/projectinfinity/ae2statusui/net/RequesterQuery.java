package com.projectinfinity.ae2statusui.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: "which ME Requesters on the network of my open screen are in range?", and with {@code full}
 * their requests too.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record RequesterQuery(int containerId, boolean full) {
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeBoolean(full);
    }

    public static RequesterQuery read(FriendlyByteBuf buf) {
        RequesterQuery q = new RequesterQuery(buf.readVarInt(), buf.readBoolean());
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return q;
    }
}
