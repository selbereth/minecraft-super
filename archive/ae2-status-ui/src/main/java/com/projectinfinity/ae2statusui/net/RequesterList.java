package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/**
 * Server to client: the in-range ME Requesters and their requests. With {@code full} false only the counts are
 * sent. {@code outOfRange} counts the other requesters on the network; {@code truncated} means the rows did not all
 * fit in the packet.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record RequesterList(int containerId, boolean full, int inRange, int outOfRange, boolean truncated,
                            List<Requester> requesters, List<Row> rows) {
    /** Kept well under Minecraft's 1 MiB limit for a custom packet. */
    private static final int MAX_BYTES = 700_000;
    private static final int MAX_NAME = 64;
    public static final int MAX_MISSING = 8;

    public record Requester(ResourceLocation dim, BlockPos pos, String name, boolean online, int slots,
                            int freeSlots) {
    }

    public record Missing(@Nullable AEKey key, long amount) {
    }

    /**
     * One used slot.
     *
     * @param requester     index into {@link #requesters}
     * @param key           null for a key type that can't be sent
     * @param keyHash       {@link #keyHash} of the key, echoed back in edits
     * @param stock         amount in the network, -1 if not known yet
     * @param submitFailure why the last job was refused, only while that record is fresh
     * @param calcMs        how long the current calculation has run, 0 if not known
     * @param missing       what the last calculation was missing, only while that record is fresh
     */
    public record Row(int requester, int slot, @Nullable AEKey key, int keyHash, long keep, long batch, boolean on,
                      RequesterStatus.Raw raw, long stock, boolean craftableOrEmitable,
                      RequesterStatus.Submit submitFailure, long calcMs, List<Missing> missing) {
        public RequesterStatus status(boolean online) {
            return RequesterStatus.of(online, on, raw, stock, keep, craftableOrEmitable, !missing.isEmpty(),
                    submitFailure, calcMs);
        }
    }

    /** Names a slot's item in an edit without sending the item's data tag back. */
    public static int keyHash(AEKey key) {
        return key.toTagGeneric().hashCode();
    }

    public void write(FriendlyByteBuf buf) {
        int start = buf.writerIndex();
        buf.writeVarInt(containerId);
        buf.writeBoolean(full);
        buf.writeVarInt(inRange);
        buf.writeVarInt(outOfRange);
        int truncatedAt = buf.writerIndex();
        buf.writeBoolean(truncated);
        if (!full) {
            return;
        }
        buf.writeVarInt(requesters.size());
        for (Requester r : requesters) {
            buf.writeResourceLocation(r.dim());
            buf.writeBlockPos(r.pos());
            buf.writeUtf(r.name().length() <= MAX_NAME ? r.name() : r.name().substring(0, MAX_NAME), MAX_NAME);
            buf.writeBoolean(r.online());
            buf.writeVarInt(r.slots());
            buf.writeVarInt(r.freeSlots());
        }
        int countAt = buf.writerIndex();
        buf.writeInt(0);
        int written = 0;
        for (Row r : rows) {
            int before = buf.writerIndex();
            buf.writeVarInt(r.requester());
            buf.writeByte(r.slot());
            writeKey(buf, r.key());
            buf.writeInt(r.keyHash());
            buf.writeVarLong(r.keep());
            buf.writeVarLong(r.batch());
            buf.writeBoolean(r.on());
            buf.writeByte(r.raw().ordinal());
            buf.writeVarLong(Math.max(-1, r.stock()) + 1);
            buf.writeBoolean(r.craftableOrEmitable());
            buf.writeByte(r.submitFailure().ordinal());
            buf.writeVarLong(r.calcMs());
            int missing = Math.min(r.missing().size(), MAX_MISSING);
            buf.writeByte(missing);
            for (Missing m : r.missing().subList(0, missing)) {
                writeKey(buf, m.key());
                buf.writeVarLong(m.amount());
            }
            if (buf.writerIndex() - start > MAX_BYTES) {
                buf.writerIndex(before);
                buf.setBoolean(truncatedAt, true);
                break;
            }
            written++;
        }
        buf.setInt(countAt, written);
    }

    public static RequesterList read(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        boolean full = buf.readBoolean();
        int inRange = buf.readVarInt();
        int outOfRange = buf.readVarInt();
        boolean truncated = buf.readBoolean();
        List<Requester> requesters = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        if (full) {
            int n = buf.readVarInt();
            for (int i = 0; i < n; i++) {
                requesters.add(new Requester(buf.readResourceLocation(), buf.readBlockPos(), buf.readUtf(MAX_NAME),
                        buf.readBoolean(), buf.readVarInt(), buf.readVarInt()));
            }
            n = buf.readInt();
            for (int i = 0; i < n; i++) {
                int requester = buf.readVarInt();
                int slot = buf.readByte();
                AEKey key = readKey(buf);
                int hash = buf.readInt();
                long keep = buf.readVarLong();
                long batch = buf.readVarLong();
                boolean on = buf.readBoolean();
                RequesterStatus.Raw raw = RequesterStatus.Raw.of(buf.readByte());
                long stock = buf.readVarLong() - 1;
                boolean craftable = buf.readBoolean();
                RequesterStatus.Submit submit = RequesterStatus.Submit.of(buf.readByte());
                long calcMs = buf.readVarLong();
                int m = Math.min(buf.readByte(), MAX_MISSING);
                List<Missing> missing = new ArrayList<>();
                for (int j = 0; j < m; j++) {
                    missing.add(new Missing(readKey(buf), buf.readVarLong()));
                }
                rows.add(new Row(requester, slot, key, hash, keep, batch, on, raw, stock, craftable, submit, calcMs,
                        missing));
            }
        }
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new RequesterList(containerId, full, inRange, outOfRange, truncated, requesters, rows);
    }

    /** A flag before each key, so a missing key (unknown key type) can be sent too. */
    private static void writeKey(FriendlyByteBuf buf, @Nullable AEKey key) {
        buf.writeBoolean(key != null);
        if (key != null) {
            AEKey.writeKey(buf, key);
        }
    }

    @Nullable
    private static AEKey readKey(FriendlyByteBuf buf) {
        return buf.readBoolean() ? AEKey.readKey(buf) : null;
    }
}
