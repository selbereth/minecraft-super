package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Server time spent on AE2 crafting calculations, per "item by source", over one summary window. Only the server
 * thread touches it.
 */
public final class CalcStats {
    public static final class Entry {
        public final String key;
        public long nanos;
        public int started;
        public int finished;
        public long maxCalcNanos;
        public String last = "";

        Entry(String key) {
            this.key = key;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();
    private long totalNanos;

    public void started(String key) {
        entry(key).started++;
    }

    /** One tick's wait for a calculation, finished or not, so a calculation that never ends still shows. */
    public void slice(String key, long nanos) {
        entry(key).nanos += nanos;
        totalNanos += nanos;
    }

    public void finished(String key, long calcNanos, String result) {
        Entry e = entry(key);
        e.finished++;
        e.maxCalcNanos = Math.max(e.maxCalcNanos, calcNanos);
        e.last = result;
    }

    public long totalNanos() {
        return totalNanos;
    }

    public int started() {
        return entries.values().stream().mapToInt(e -> e.started).sum();
    }

    public int finished() {
        return entries.values().stream().mapToInt(e -> e.finished).sum();
    }

    /** The {@code n} entries that cost the most server time, most first. */
    public List<Entry> top(int n) {
        List<Entry> all = new ArrayList<>(entries.values());
        all.sort(Comparator.comparingLong((Entry e) -> e.nanos).reversed());
        return all.subList(0, Math.min(n, all.size()));
    }

    public void clear() {
        entries.clear();
        totalNanos = 0;
    }

    private Entry entry(String key) {
        return entries.computeIfAbsent(key, Entry::new);
    }
}
