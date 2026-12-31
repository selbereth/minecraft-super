package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: "where is the provider of this item, on the network of my open screen?".
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record LocateQuery(int containerId, AEKey what) {
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        AEKey.writeKey(buf, what);
    }

    public static LocateQuery read(FriendlyByteBuf buf) {
        LocateQuery q = new LocateQuery(buf.readVarInt(), AEKey.readKey(buf));
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return q;
    }
}
