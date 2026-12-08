package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The crafting calculations running now and the ones that ended recently, for the Calculating screen. Callers
 * synchronize; times are passed in so it can be tested.
 */
public final class CalcBoard<K> {
    /** Ended calculations kept for the screen, newest first. */
    public static final int MAX_ENDED = 60;
    /** Missing items kept per ended calculation, most first. */
    public static final int MAX_MISSING = 8;
    /** Length of the window behind {@link #recentShare}. */
    public static final long WINDOW_MS = 60_000;

    public record Missing<K>(K key, long amount) {
    }

    public static final class Live<K> {
        public final long id;
        public final K key;
        public final long amount;
        public final String source;
        public final boolean requester;
        public final long startMs;
        public long serverNanos;
        public int ticks;
        public long lastSeenMs;

        Live(long id, K key, long amount, String source, boolean requester, long startMs) {
            this.id = id;
            this.key = key;
            this.amount = amount;
            this.source = source;
            this.requester = requester;
            this.startMs = startMs;
            this.lastSeenMs = startMs;
        }
    }

    public record Ended<K>(long id, K key, long amount, String source, long startMs, long endMs, long serverNanos,
                           int ticks, String result, boolean failed, List<Missing<K>> missing) {
    }

    private final Map<Long, Live<K>> live = new HashMap<>();
    private final Deque<Ended<K>> ended = new ArrayDeque<>();
    /** Server-thread time on calculations per second, for the last {@link #WINDOW_MS}. */
    private final long[] bucketNanos = new long[(int) (WINDOW_MS / 1000)];
    private final long[] bucketSecond = new long[bucketNanos.length];

    public void start(long id, K key, long amount, String source, boolean requester, long nowMs, long buildNanos) {
        Live<K> l = new Live<>(id, key, amount, source, requester, nowMs);
        live.put(id, l);
        slice(id, nowMs, buildNanos, false);
    }

    /** Time the server thread spent on calculation {@code id}; {@code ticked} if it waited for it this tick. */
    public void slice(long id, long nowMs, long nanos, boolean ticked) {
        Live<K> l = live.get(id);
        if (l != null) {
            l.serverNanos += nanos;
            l.lastSeenMs = nowMs;
            if (ticked) {
                l.ticks++;
            }
        }
        long second = Math.floorDiv(nowMs, 1000);
        int i = (int) Math.floorMod(second, (long) bucketNanos.length);
        if (bucketSecond[i] != second) {
            bucketSecond[i] = second;
            bucketNanos[i] = 0;
        }
        bucketNanos[i] += nanos;
    }

    /** Moves {@code id} to the ended list. Unknown ids (already ended) are ignored. */
    public void finish(long id, long nowMs, String result, boolean failed, List<Missing<K>> missing) {
        Live<K> l = live.remove(id);
        if (l == null) {
            return;
        }
        List<Missing<K>> top = new ArrayList<>(missing);
        top.sort(Comparator.comparingLong((Missing<K> m) -> m.amount()).reversed());
        ended.addFirst(new Ended<>(l.id, l.key, l.amount, l.source, l.startMs, nowMs, l.serverNanos, l.ticks, result,
                failed, List.copyOf(top.subList(0, Math.min(MAX_MISSING, top.size())))));
        while (ended.size() > MAX_ENDED) {
            ended.removeLast();
        }
    }

    /** Forgets a live calculation without listing it as ended (it never ran). */
    public void drop(long id) {
        live.remove(id);
    }

    /** Forgets everything (server stopped). */
    public void clear() {
        live.clear();
        ended.clear();
        java.util.Arrays.fill(bucketNanos, 0);
    }

    public boolean isLive(long id) {
        return live.containsKey(id);
    }

    /** Running calculations, the one that has cost the most server time first. */
    public List<Live<K>> live() {
        List<Live<K>> all = new ArrayList<>(live.values());
        all.sort(Comparator.comparingLong((Live<K> l) -> l.serverNanos).reversed().thenComparingLong(l -> l.id));
        return all;
    }

    /** Ended calculations, newest first. */
    public List<Ended<K>> ended() {
        return new ArrayList<>(ended);
    }

    /** Running calculations not seen by the server thread since {@code beforeMs}. */
    public List<Live<K>> unseenSince(long beforeMs) {
        return live.values().stream().filter(l -> l.lastSeenMs < beforeMs).toList();
    }

    /** Share (0..1) of the last {@link #WINDOW_MS} the server thread spent on calculations. */
    public double recentShare(long nowMs) {
        long nowSecond = Math.floorDiv(nowMs, 1000);
        long total = 0;
        for (int i = 0; i < bucketNanos.length; i++) {
            if (bucketSecond[i] > nowSecond - bucketNanos.length && bucketSecond[i] <= nowSecond) {
                total += bucketNanos[i];
            }
        }
        return total / (WINDOW_MS * 1_000_000.0);
    }
}
