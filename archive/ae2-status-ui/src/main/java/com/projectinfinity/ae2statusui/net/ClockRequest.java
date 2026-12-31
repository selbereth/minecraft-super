package com.projectinfinity.ae2statusui.net;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Client to server: "send the change times of the CPUs on my open screen, with per-item times for this CPU".
 * detailSerial is the selected CPU's serial, or -1 on a crafting CPU block's own screen.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record ClockRequest(int containerId, int detailSerial) {
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeInt(detailSerial);
    }

    public static ClockRequest read(FriendlyByteBuf buf) {
        ClockRequest r = new ClockRequest(buf.readVarInt(), buf.readInt());
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return r;
    }
}
