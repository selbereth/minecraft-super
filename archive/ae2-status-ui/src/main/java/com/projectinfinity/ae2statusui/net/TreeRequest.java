package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: "what is under this item in the job on my open screen?".
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record TreeRequest(int containerId, AEKey root) {
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        AEKey.writeKey(buf, root);
    }

    public static TreeRequest read(FriendlyByteBuf buf) {
        TreeRequest r = new TreeRequest(buf.readVarInt(), AEKey.readKey(buf));
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return r;
    }
}
