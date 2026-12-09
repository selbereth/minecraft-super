package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * Server-side change times of one crafting job, fed by AE2's own per-CPU change listener. AE2 calls it for every
 * change on every CPU whether or not anyone has a screen open, so these times are complete and the same for every
 * player. Pure data, no Minecraft types, so it can be unit tested.
 */
public final class RowClock<K> {
    /** Change times kept per item, for the "Trickling" status. */
    public static final int MAX_CHANGES = 16;
    /** A job younger than this when the clock starts counts as seen from its start. */
    public static final long EXACT_START_MS = 10_000;

    /** When an item last changed, and its recent change times (oldest first). */
    public static final class Entry {
        public long lastChangeMs;
        public final ArrayDeque<Long> changes = new ArrayDeque<>();
    }

    /** Identity of the job these times belong to (AE2's per-job time tracker object). */
    public final Object job;
    /** Start of the job if {@link #exactStart}, otherwise when this clock started watching it. */
    public final long startMs;
    /** True when the clock saw the job start: an item with no entry has not changed since {@link #startMs}. */
    public final boolean exactStart;
    private final Map<K, Entry> entries = new HashMap<>();
    private long lastAnyChangeMs;
    private long progressChangeMs;
    private long lastRemaining = -1;

    /** jobAgeMs: how old the job already is (AE2's elapsed time) when the clock starts. */
    public RowClock(Object job, long jobAgeMs, long nowMs) {
        this.job = job;
        this.exactStart = jobAgeMs >= 0 && jobAgeMs < EXACT_START_MS;
        this.startMs = exactStart ? nowMs - jobAgeMs : nowMs;
        this.lastAnyChangeMs = startMs;
        this.progressChangeMs = startMs;
    }

    /** Items AE2 reported since the last {@link #observe} pass; most reports are not real changes. */
    public final java.util.Set<K> dirty = new java.util.HashSet<>();
    /** Last amounts seen per item: stored and waiting for (out in a machine). */
    private final Map<K, long[]> amounts = new HashMap<>();

    /**
     * Checks a reported item's amounts after the tick. AE2 reports an item whenever it touches it, including
     * every tick for the inputs of a task that is waiting (taken out and put back), so only a real difference counts.
     * Scheduled amounts need no check: a push always changes the output's "waiting for" amount too.
     * An item seen for the first time counts as changed only if the clock saw the job start.
     */
    public void observe(K key, long stored, long waitingFor, long nowMs) {
        long[] was = amounts.get(key);
        if (was != null && was[0] == stored && was[1] == waitingFor) {
            return;
        }
        amounts.put(key, new long[] {stored, waitingFor});
        if (was != null || exactStart) {
            changed(key, nowMs);
        }
    }

    public void changed(K key, long nowMs) {
        Entry e = entries.computeIfAbsent(key, k -> new Entry());
        e.lastChangeMs = nowMs;
        e.changes.addLast(nowMs);
        prune(e, nowMs);
        lastAnyChangeMs = nowMs;
    }

    /** Remaining item count of the job (AE2's progress). Only a different number counts as progress. */
    public void remaining(long remaining, long nowMs) {
        if (lastRemaining >= 0 && remaining != lastRemaining) {
            progressChangeMs = nowMs;
        }
        lastRemaining = remaining;
    }

    private static void prune(Entry e, long nowMs) {
        long cutoff = nowMs - Stall.HISTORY_MS;
        while (!e.changes.isEmpty() && (e.changes.peekFirst() < cutoff || e.changes.size() > MAX_CHANGES)) {
            e.changes.pollFirst();
        }
    }

    /** Entries of every item that changed while the clock watched; old change times are dropped first. */
    public Map<K, Entry> entries(long nowMs) {
        for (Entry e : entries.values()) {
            prune(e, nowMs);
        }
        return entries;
    }

    public long lastAnyChangeMs() {
        return lastAnyChangeMs;
    }

    public long progressChangeMs() {
        return progressChangeMs;
    }
}
