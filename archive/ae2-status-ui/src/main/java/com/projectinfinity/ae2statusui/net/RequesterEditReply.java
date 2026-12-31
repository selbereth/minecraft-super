package com.projectinfinity.ae2statusui.net;

import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: what happened to each entry of a {@link RequesterEdit}, in the request's order.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record RequesterEditReply(int containerId, int opId, List<Result> results) {
    /**
     * @param dimIndex index into the request's dims, and with pos and slot where the entry applied: for an ADD to
     *                 the first free slot, the slot chosen (-1 if its dimension is not among the dims)
     * @param keyHash  only for that ADD: the {@link RequesterList#keyHash} of the key as the server stored it, which
     *                 can differ from the client's; else 0
     */
    public record Result(Code code, int dimIndex, long pos, int slot, int keyHash) {
        public Result(Code code, int dimIndex, long pos, int slot) {
            this(code, dimIndex, pos, slot, 0);
        }
    }

    /** The same answer for every entry. */
    public static RequesterEditReply all(RequesterEdit edit, Code code) {
        return new RequesterEditReply(edit.containerId(), edit.opId(), edit.entries().stream()
                .map(e -> new Result(code, e.dimIndex(), e.pos(), e.slot()))
                .toList());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(opId);
        buf.writeVarInt(results.size());
        for (Result r : results) {
            buf.writeByte(r.code().ordinal());
            buf.writeVarInt(r.dimIndex());
            buf.writeLong(r.pos());
            buf.writeByte(r.slot());
            buf.writeInt(r.keyHash());
        }
    }

    public static RequesterEditReply read(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        int opId = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), RequesterEdit.MAX_ENTRIES);
        List<Result> results = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int code = buf.readByte();
            results.add(new Result(code >= 0 && code < Code.values().length ? Code.values()[code] : Code.FAILED,
                    buf.readVarInt(), buf.readLong(), buf.readByte(), buf.readInt()));
        }
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new RequesterEditReply(containerId, opId, results);
    }
}
