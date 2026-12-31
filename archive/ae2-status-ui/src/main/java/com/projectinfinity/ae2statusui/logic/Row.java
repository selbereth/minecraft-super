package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayDeque;

/** One job-table row. Pure data, no Minecraft types, so it can be unit tested. */
public final class Row<K> {
    /** One point of the sparkline history: Crafting (active) and Scheduled (pending) at a moment. */
    public record Sample(long timeMs, long active, long pending) {
    }

    public long serial;
    public final K key;
    public long stored;
    public long active;
    public long pending;
    public boolean finished;
    public final long firstSeenMs;
    public long lastChangeMs;
    /**
     * False while the row is only known from a full update (first sighting): lastChangeMs is then when we
     * first saw it, and the real last change may be much older. True once a change was watched.
     */
    public boolean known = true;
    /** Times of count changes inside the history window, oldest first. */
    public final ArrayDeque<Long> changeTimes = new ArrayDeque<>();
    public final ArrayDeque<Sample> samples = new ArrayDeque<>();

    Row(long serial, K key, long nowMs) {
        this.serial = serial;
        this.key = key;
        this.firstSeenMs = nowMs;
        this.lastChangeMs = nowMs;
    }

    void record(long nowMs) {
        lastChangeMs = nowMs;
        changeTimes.addLast(nowMs);
        samples.addLast(new Sample(nowMs, active, pending));
        long cutoff = nowMs - Stall.HISTORY_MS;
        while (!changeTimes.isEmpty() && changeTimes.peekFirst() < cutoff) {
            changeTimes.pollFirst();
        }
        // Keep one sample older than the window so the sparkline has a starting value.
        while (samples.size() > 1) {
            Sample first = samples.pollFirst();
            if (samples.peekFirst().timeMs() >= cutoff) {
                samples.addFirst(first);
                break;
            }
        }
        while (samples.size() > 512) {
            samples.pollFirst();
        }
    }

    public int changesInWindow(long nowMs) {
        long cutoff = nowMs - Stall.HISTORY_MS;
        int n = 0;
        for (long t : changeTimes) {
            if (t >= cutoff) {
                n++;
            }
        }
        return n;
    }
}
