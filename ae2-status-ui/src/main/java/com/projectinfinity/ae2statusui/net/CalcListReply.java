package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

/**
 * Server to client: the AE2 crafting calculations running on the server and the ones that ended recently. Times
 * are ages measured on the server, so the two clocks don't need to agree. {@code allowed} is false for a player
 * who may not see them (not an operator); the lists are then empty. {@code message} answers a cancel ("" if none).
 * {@code runningTotal} counts every running calculation, including those not sent. {@code probes} says what each
 * running calculation is planning (by id; a server before 0.5.0 sends none).
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record CalcListReply(boolean allowed, double recentShare, List<Running> running, List<Done> done,
                            String message, int runningTotal, List<Probe> probes) {
    /** Kept well under Minecraft's 1 MiB limit for a custom packet. Ended calculations are dropped first. */
    private static final int MAX_BYTES = 700_000;
    private static final int MAX_TEXT = 256;

    public record Item(@Nullable AEKey key, long amount) {
    }

    public record Running(long id, @Nullable AEKey key, long amount, String source, boolean requester, long ageMs,
                          long serverMs, int ticks, boolean cancellable) {
    }

    public record Done(long id, @Nullable AEKey key, long amount, String source, long agoMs, long wallMs,
                       long serverMs, String result, boolean failed, List<Item> missing) {
    }

    /** An item a calculation keeps planning: times asked for, crafts tried, patterns found (-1 = never crafted). */
    public record Hot(@Nullable AEKey key, long requests, long crafts, int patterns) {
    }

    /** What running calculation {@code id} is doing; see CalcProbe.View. */
    public record Probe(long id, int attempt, long attemptAmount, boolean listingMissing, long steps, List<Hot> hot) {
    }

    public static CalcListReply denied() {
        return new CalcListReply(false, 0, List.of(), List.of(), "", 0, List.of());
    }

    @Nullable
    public Probe probe(long id) {
        for (Probe p : probes) {
            if (p.id() == id) {
                return p;
            }
        }
        return null;
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeBoolean(allowed);
        buf.writeDouble(recentShare);
        int start = buf.writerIndex();
        int countAt = buf.writerIndex();
        buf.writeInt(0);
        int written = 0;
        for (Running r : running) {
            int before = buf.writerIndex();
            buf.writeVarLong(r.id());
            writeKey(buf, r.key());
            buf.writeVarLong(r.amount());
            buf.writeUtf(clip(r.source()), MAX_TEXT);
            buf.writeBoolean(r.requester());
            buf.writeVarLong(r.ageMs());
            buf.writeVarLong(r.serverMs());
            buf.writeVarInt(r.ticks());
            buf.writeBoolean(r.cancellable());
            if (buf.writerIndex() - start > MAX_BYTES) {
                buf.writerIndex(before);
                break;
            }
            written++;
        }
        buf.setInt(countAt, written);
        countAt = buf.writerIndex();
        buf.writeInt(0);
        written = 0;
        for (Done d : done) {
            int before = buf.writerIndex();
            buf.writeVarLong(d.id());
            writeKey(buf, d.key());
            buf.writeVarLong(d.amount());
            buf.writeUtf(clip(d.source()), MAX_TEXT);
            buf.writeVarLong(d.agoMs());
            buf.writeVarLong(d.wallMs());
            buf.writeVarLong(d.serverMs());
            buf.writeUtf(clip(d.result()), MAX_TEXT);
            buf.writeBoolean(d.failed());
            buf.writeVarInt(d.missing().size());
            for (Item i : d.missing()) {
                writeKey(buf, i.key());
                buf.writeVarLong(i.amount());
            }
            if (buf.writerIndex() - start > MAX_BYTES) {
                buf.writerIndex(before);
                break;
            }
            written++;
        }
        buf.setInt(countAt, written);
        buf.writeUtf(clip(message), MAX_TEXT);
        buf.writeVarInt(runningTotal);
        countAt = buf.writerIndex();
        buf.writeInt(0);
        written = 0;
        for (Probe p : probes) {
            int before = buf.writerIndex();
            buf.writeVarLong(p.id());
            buf.writeVarInt(p.attempt());
            buf.writeVarLong(p.attemptAmount());
            buf.writeBoolean(p.listingMissing());
            buf.writeVarLong(p.steps());
            buf.writeVarInt(p.hot().size());
            for (Hot h : p.hot()) {
                writeKey(buf, h.key());
                buf.writeVarLong(h.requests());
                buf.writeVarLong(h.crafts());
                buf.writeVarInt(h.patterns() + 1);
            }
            if (buf.writerIndex() - start > MAX_BYTES) {
                buf.writerIndex(before);
                break;
            }
            written++;
        }
        buf.setInt(countAt, written);
    }

    public CalcListReply withMessage(String message) {
        return new CalcListReply(allowed, recentShare, running, done, message, runningTotal, probes);
    }

    public static CalcListReply read(FriendlyByteBuf buf) {
        boolean allowed = buf.readBoolean();
        double share = buf.readDouble();
        int n = buf.readInt();
        List<Running> running = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            running.add(new Running(buf.readVarLong(), readKey(buf), buf.readVarLong(), buf.readUtf(MAX_TEXT),
                    buf.readBoolean(), buf.readVarLong(), buf.readVarLong(), buf.readVarInt(), buf.readBoolean()));
        }
        n = buf.readInt();
        List<Done> done = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            long id = buf.readVarLong();
            AEKey key = readKey(buf);
            long amount = buf.readVarLong();
            String source = buf.readUtf(MAX_TEXT);
            long ago = buf.readVarLong();
            long wall = buf.readVarLong();
            long server = buf.readVarLong();
            String result = buf.readUtf(MAX_TEXT);
            boolean failed = buf.readBoolean();
            int m = buf.readVarInt();
            List<Item> missing = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                missing.add(new Item(readKey(buf), buf.readVarLong()));
            }
            done.add(new Done(id, key, amount, source, ago, wall, server, result, failed, missing));
        }
        String message = buf.readUtf(MAX_TEXT);
        int total = buf.readVarInt();
        List<Probe> probes = new ArrayList<>();
        if (buf.readableBytes() > 0) { // a server before 0.5.0 stops here
            n = buf.readInt();
            for (int i = 0; i < n; i++) {
                long id = buf.readVarLong();
                int attempt = buf.readVarInt();
                long attemptAmount = buf.readVarLong();
                boolean listing = buf.readBoolean();
                long steps = buf.readVarLong();
                int m = buf.readVarInt();
                List<Hot> hot = new ArrayList<>();
                for (int j = 0; j < m; j++) {
                    hot.add(new Hot(readKey(buf), buf.readVarLong(), buf.readVarLong(), buf.readVarInt() - 1));
                }
                probes.add(new Probe(id, attempt, attemptAmount, listing, steps, hot));
            }
        }
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new CalcListReply(allowed, share, running, done, message, total, probes);
    }

    private static String clip(String s) {
        return s.length() <= MAX_TEXT ? s : s.substring(0, MAX_TEXT - 3) + "...";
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
