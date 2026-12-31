package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import com.projectinfinity.ae2statusui.logic.RequesterUndo.Change;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Client to server: changes to requests. {@code opId} comes back in the reply.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record RequesterEdit(int containerId, int opId, List<ResourceLocation> dims, List<Entry> entries) {
    public static final int MAX_DIMS = 8;
    public static final int MAX_ENTRIES = 256;
    /** The client refuses to ADD a key that encodes to more than this. */
    public static final int MAX_KEY_BYTES = 16 * 1024;
    /** Minecraft refuses a client-to-server custom payload over 32767 bytes; leave room for the channel's own bytes. */
    private static final int MAX_BYTES = 32_000;

    /**
     * One change to one slot; fields an op does not send are 0, null or false.
     *
     * @param dimIndex    index into {@link #dims}, -1 with slot -1 for an ADD to the first free slot
     * @param pos         packed block position of the requester
     * @param keyHash     all but ADD: the slot's key as the client knows it
     * @param expectedOld SET_*: the value the client saw (0 or 1 for on/off), newValue the one to set
     * @param key         ADD: the new request, with keep, batch and on
     */
    public record Entry(int dimIndex, long pos, int slot, Op op, int keyHash, long expectedOld, long newValue,
                        @Nullable AEKey key, long keep, long batch, boolean on) {
        public static Entry of(int dimIndex, Change<AEKey> c) {
            return switch (c.op()) {
                case SET_ON, SET_KEEP, SET_BATCH -> new Entry(dimIndex, c.pos(), c.slot(), c.op(), c.keyHash(),
                        c.oldValue(), c.newValue(), null, 0, 0, false);
                case REMOVE -> new Entry(dimIndex, c.pos(), c.slot(), c.op(), c.keyHash(), 0, 0, null, 0, 0, false);
                case ADD -> new Entry(dimIndex, c.pos(), c.slot(), c.op(), 0, 0, 0, c.key(), c.keep(), c.batch(),
                        c.on());
            };
        }

        private void write(FriendlyByteBuf buf) {
            buf.writeVarInt(dimIndex);
            buf.writeLong(pos);
            buf.writeByte(slot);
            buf.writeByte(op.ordinal());
            switch (op) {
                case SET_ON, SET_KEEP, SET_BATCH -> {
                    buf.writeInt(keyHash);
                    buf.writeVarLong(expectedOld);
                    buf.writeVarLong(newValue);
                }
                case REMOVE -> buf.writeInt(keyHash);
                case ADD -> {
                    buf.writeBoolean(key != null);
                    if (key != null) {
                        AEKey.writeKey(buf, key);
                    }
                    buf.writeVarLong(keep);
                    buf.writeVarLong(batch);
                    buf.writeBoolean(on);
                }
            }
        }

        private static Entry read(FriendlyByteBuf buf) {
            int dimIndex = buf.readVarInt();
            long pos = buf.readLong();
            int slot = buf.readByte();
            Op op = Op.values()[buf.readByte()];
            return switch (op) {
                case SET_ON, SET_KEEP, SET_BATCH -> new Entry(dimIndex, pos, slot, op, buf.readInt(),
                        buf.readVarLong(), buf.readVarLong(), null, 0, 0, false);
                case REMOVE -> new Entry(dimIndex, pos, slot, op, buf.readInt(), 0, 0, null, 0, 0, false);
                case ADD -> new Entry(dimIndex, pos, slot, op, 0, 0, 0,
                        buf.readBoolean() ? AEKey.readKey(buf) : null, buf.readVarLong(), buf.readVarLong(),
                        buf.readBoolean());
            };
        }
    }

    /**
     * The packets for these changes, in order, with op ids from {@code firstOpId} up. Each packet's entries are the
     * next changes of the list, so the replies' results put end to end match it.
     *
     * @param listedDims the dimensions of the listed requesters, so a reply can name where an ADD went
     */
    public static List<RequesterEdit> split(int containerId, int firstOpId, List<String> listedDims,
                                            List<Change<AEKey>> changes) {
        Set<String> names = new LinkedHashSet<>();
        for (Change<AEKey> c : changes) {
            if (c.dim() != null) {
                names.add(c.dim());
            }
        }
        names.addAll(listedDims);
        List<String> order = names.stream().limit(MAX_DIMS).toList();
        List<ResourceLocation> dims = order.stream().map(ResourceLocation::tryParse).toList();
        List<RequesterEdit> out = new ArrayList<>();
        List<Entry> entries = new ArrayList<>();
        FriendlyByteBuf measure = new FriendlyByteBuf(Unpooled.buffer());
        try {
            new RequesterEdit(containerId, firstOpId, dims, List.of()).write(measure);
            int header = measure.readableBytes() + 8; // room for longer op id and entry count
            int size = header;
            for (Change<AEKey> c : changes) {
                Entry e = Entry.of(c.dim() == null ? -1 : order.indexOf(c.dim()), c);
                measure.clear();
                e.write(measure);
                int bytes = measure.readableBytes();
                if (!entries.isEmpty() && (entries.size() == MAX_ENTRIES || size + bytes > MAX_BYTES)) {
                    out.add(new RequesterEdit(containerId, firstOpId + out.size(), dims, entries));
                    entries = new ArrayList<>();
                    size = header;
                }
                entries.add(e);
                size += bytes;
            }
        } finally {
            measure.release();
        }
        if (!entries.isEmpty()) {
            out.add(new RequesterEdit(containerId, firstOpId + out.size(), dims, entries));
        }
        return out;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(opId);
        buf.writeVarInt(dims.size());
        dims.forEach(buf::writeResourceLocation);
        buf.writeVarInt(entries.size());
        for (Entry e : entries) {
            e.write(buf);
        }
    }

    public static RequesterEdit read(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        int opId = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), MAX_DIMS);
        List<ResourceLocation> dims = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            dims.add(buf.readResourceLocation());
        }
        n = Math.min(buf.readVarInt(), MAX_ENTRIES);
        List<Entry> entries = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            entries.add(Entry.read(buf));
        }
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new RequesterEdit(containerId, opId, dims, entries);
    }
}
