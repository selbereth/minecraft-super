package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.PushWhy;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

/**
 * Server to client: change times of the busy CPUs on the open screen. Times are ages in milliseconds (server now
 * minus the time), so the two clocks need not agree. Only add fields at the end, so that older and newer versions
 * keep understanding each other.
 */
public record ClockReply(int containerId, List<Cpu> cpus, List<Why> why) {
    /** Kept well under Minecraft's 1 MiB limit for a custom packet; items past it are left out. */
    private static final int MAX_BYTES = 700_000;

    /**
     * One busy CPU. sinceStartMs: age of the job if exactStart, otherwise how long the server has watched it.
     * items is null unless this CPU's per-item times were asked for; an item missing from it has not changed
     * since the start, unless truncated says the list was cut to fit the packet (then nothing is known about it).
     */
    public record Cpu(int serial, AEKey job, long sinceStartMs, boolean exactStart, long sinceAnyChangeMs,
                      long sinceProgressMs, @Nullable List<Item> items, boolean truncated) {
    }

    /** One item: how long ago it last changed, and the ages of its recent changes (oldest first). */
    public record Item(AEKey key, long sinceChangeMs, List<Long> changeAges) {
    }

    /**
     * Why an item of the detailed CPU has not been sent to a machine. other: the missing ingredient, or the one the
     * machine will not take. shortBy: how much of a missing ingredient one craft is short. pos and machine: the
     * machine (or provider) concerned, when known.
     */
    public record Why(AEKey item, PushWhy why, @Nullable AEKey other, long shortBy, @Nullable BlockPos pos,
                      @Nullable Component machine) {
        public Why forItem(AEKey key) {
            return new Why(key, why, other, shortBy, pos, machine);
        }
    }

    public ClockReply(int containerId, List<Cpu> cpus) {
        this(containerId, cpus, List.of());
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeVarInt(cpus.size());
        int start = buf.writerIndex();
        for (Cpu c : cpus) {
            buf.writeInt(c.serial());
            AEKey.writeKey(buf, c.job());
            buf.writeVarLong(Math.max(0, c.sinceStartMs()));
            buf.writeBoolean(c.exactStart());
            buf.writeVarLong(Math.max(0, c.sinceAnyChangeMs()));
            buf.writeVarLong(Math.max(0, c.sinceProgressMs()));
            buf.writeBoolean(c.items() != null);
            if (c.items() != null) {
                int countAt = buf.writerIndex();
                buf.writeInt(0);
                int written = 0;
                boolean cut = c.truncated();
                for (Item it : c.items()) {
                    int before = buf.writerIndex();
                    AEKey.writeKey(buf, it.key());
                    buf.writeVarLong(Math.max(0, it.sinceChangeMs()));
                    buf.writeVarInt(it.changeAges().size());
                    for (long age : it.changeAges()) {
                        buf.writeVarLong(Math.max(0, age));
                    }
                    if (buf.writerIndex() - start > MAX_BYTES) {
                        buf.writerIndex(before);
                        cut = true;
                        break;
                    }
                    written++;
                }
                buf.setInt(countAt, written);
                buf.writeBoolean(cut);
            }
        }
        writeWhy(buf, start);
    }

    private void writeWhy(FriendlyByteBuf buf, int start) {
        int countAt = buf.writerIndex();
        buf.writeInt(0);
        int written = 0;
        for (Why w : why) {
            int before = buf.writerIndex();
            AEKey.writeKey(buf, w.item());
            buf.writeVarInt(w.why().ordinal());
            buf.writeBoolean(w.other() != null);
            if (w.other() != null) {
                AEKey.writeKey(buf, w.other());
            }
            buf.writeVarLong(Math.max(0, w.shortBy()));
            buf.writeBoolean(w.pos() != null);
            if (w.pos() != null) {
                buf.writeBlockPos(w.pos());
            }
            buf.writeBoolean(w.machine() != null);
            if (w.machine() != null) {
                buf.writeComponent(w.machine());
            }
            if (buf.writerIndex() - start > MAX_BYTES) {
                buf.writerIndex(before);
                break;
            }
            written++;
        }
        buf.setInt(countAt, written);
    }

    private static List<Why> readWhy(FriendlyByteBuf buf) {
        if (!buf.isReadable()) {
            return List.of(); // an older server sends no reasons
        }
        int n = buf.readInt();
        List<Why> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            AEKey item = AEKey.readKey(buf);
            PushWhy code = PushWhy.byId(buf.readVarInt());
            AEKey other = buf.readBoolean() ? AEKey.readKey(buf) : null;
            long shortBy = buf.readVarLong();
            BlockPos pos = buf.readBoolean() ? buf.readBlockPos() : null;
            Component machine = buf.readBoolean() ? buf.readComponent() : null;
            if (item != null && code != null) {
                out.add(new Why(item, code, other, shortBy, pos, machine));
            }
        }
        return out;
    }

    public static ClockReply read(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        int n = buf.readVarInt();
        List<Cpu> cpus = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            int serial = buf.readInt();
            AEKey job = AEKey.readKey(buf);
            long sinceStart = buf.readVarLong();
            boolean exact = buf.readBoolean();
            long sinceAny = buf.readVarLong();
            long sinceProgress = buf.readVarLong();
            List<Item> items = null;
            boolean truncated = false;
            if (buf.readBoolean()) {
                int count = buf.readInt();
                items = new ArrayList<>(count);
                for (int j = 0; j < count; j++) {
                    AEKey key = AEKey.readKey(buf);
                    long since = buf.readVarLong();
                    int changes = buf.readVarInt();
                    List<Long> ages = new ArrayList<>(changes);
                    for (int k = 0; k < changes; k++) {
                        ages.add(buf.readVarLong());
                    }
                    if (key != null) {
                        items.add(new Item(key, since, ages));
                    }
                }
                truncated = buf.readBoolean();
            }
            cpus.add(new Cpu(serial, job, sinceStart, exact, sinceAny, sinceProgress, items, truncated));
        }
        List<Why> why = readWhy(buf);
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new ClockReply(containerId, cpus, why);
    }
}
