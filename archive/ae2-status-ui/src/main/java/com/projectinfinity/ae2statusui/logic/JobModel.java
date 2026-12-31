package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Stable-order merge of AE2's crafting status updates.
 * Order rules: rows are ordered by AE2 serial (first appearance); new rows append at the bottom;
 * rows whose counts all drop to zero stay (finished) until the job ends; the order only changes
 * when {@link #sortOnce} is called.
 * A full update is merged by item key (AE2 renumbers serials after a CPU switch), so rows keep their
 * position and their "last changed" history; only rows whose numbers really differ get a new change time.
 */
public final class JobModel<K> {
    /** One entry of an AE2 CraftingStatus. key is null on incremental updates for known serials. */
    public record Update<K>(long serial, K key, long stored, long active, long pending, boolean deleted) {
        /** Deleted = all three counts are zero (AE2's own rule). */
        public Update(long serial, K key, long stored, long active, long pending) {
            this(serial, key, stored, active, pending, stored == 0 && active == 0 && pending == 0);
        }

        public boolean isDeleted() {
            return deleted;
        }
    }

    private final List<Row<K>> order = new ArrayList<>();
    private final Map<Long, Row<K>> bySerial = new HashMap<>();
    private long lastAnyChangeMs;
    private long remaining = -1;

    /** Rows in display order. */
    public List<Row<K>> rows() {
        return Collections.unmodifiableList(order);
    }

    public boolean hasLiveRows() {
        for (Row<K> r : order) {
            if (!r.finished) {
                return true;
            }
        }
        return false;
    }

    /** Rows that are actually waiting on something: Crafting or Scheduled above zero (stored-only rows are not). */
    public boolean hasWaitingRows() {
        for (Row<K> r : order) {
            if (!r.finished && (r.active > 0 || r.pending > 0)) {
                return true;
            }
        }
        return false;
    }

    public long lastAnyChangeMs() {
        return lastAnyChangeMs;
    }

    public boolean isEmpty() {
        return order.isEmpty();
    }

    public void clear() {
        order.clear();
        bySerial.clear();
        remaining = -1;
    }

    /**
     * Applies one status packet. full = AE2 "fullStatus" (everything the CPU currently tracks),
     * otherwise incremental.
     */
    public void apply(boolean full, long remainingItems, List<Update<K>> updates, long nowMs) {
        List<Update<K>> sorted = new ArrayList<>(updates);
        sorted.sort(Comparator.comparingLong(Update::serial));
        if (full) {
            applyFull(sorted, nowMs);
        } else {
            applyIncremental(sorted, nowMs);
        }
        if (remainingItems != remaining) {
            remaining = remainingItems;
            lastAnyChangeMs = nowMs;
        }
    }

    private void applyFull(List<Update<K>> sorted, long nowMs) {
        bySerial.clear(); // serials are reassigned by the server after a reset
        Map<K, Row<K>> byKey = new HashMap<>();
        for (Row<K> r : order) {
            byKey.putIfAbsent(r.key, r);
        }
        Set<Row<K>> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Update<K> u : sorted) {
            if (u.isDeleted() || u.key() == null) {
                continue;
            }
            Row<K> row = byKey.get(u.key());
            if (row == null) {
                row = newRow(u, nowMs);
                row.known = false; // first sighting: we did not see it change
            } else {
                row.serial = u.serial();
                if (update(row, u, nowMs)) {
                    // Changed while this CPU was not selected, at some unknown time: not a change we watched.
                    row.known = false;
                }
            }
            bySerial.put(u.serial(), row);
            seen.add(row);
        }
        // Rows the server no longer lists are finished (all counts zero), not removed.
        for (Row<K> r : order) {
            if (!seen.contains(r) && !r.finished) {
                finish(r, nowMs);
            }
        }
    }

    private void applyIncremental(List<Update<K>> sorted, long nowMs) {
        if (!order.isEmpty() && !hasLiveRows()) {
            // Every row was finished and now a live row arrives: a new job started, drop the old rows.
            for (Update<K> u : sorted) {
                if (!u.isDeleted()) {
                    clear();
                    lastAnyChangeMs = nowMs;
                    break;
                }
            }
        }
        for (Update<K> u : sorted) {
            Row<K> row = bySerial.get(u.serial());
            if (row == null) {
                if (u.isDeleted() || u.key() == null) {
                    continue; // nothing to show or track
                }
                row = reviveFinishedByKey(u);
                if (row == null) {
                    newRow(u, nowMs);
                    continue;
                }
            }
            if (u.isDeleted()) {
                if (!row.finished) {
                    finish(row, nowMs);
                }
                continue;
            }
            update(row, u, nowMs);
        }
    }

    private Row<K> newRow(Update<K> u, long nowMs) {
        Row<K> row = new Row<>(u.serial(), u.key(), nowMs);
        order.add(row);
        bySerial.put(u.serial(), row);
        row.stored = u.stored();
        row.active = u.active();
        row.pending = u.pending();
        row.record(nowMs);
        lastAnyChangeMs = nowMs;
        return row;
    }

    private void finish(Row<K> row, long nowMs) {
        row.finished = true;
        row.stored = 0;
        row.active = 0;
        row.pending = 0;
        row.record(nowMs);
        lastAnyChangeMs = nowMs;
    }

    /** Only a real difference in the numbers (or coming back from finished) counts as a change. */
    private boolean update(Row<K> row, Update<K> u, long nowMs) {
        boolean changed = row.finished || row.stored != u.stored() || row.active != u.active()
                || row.pending != u.pending();
        row.finished = false;
        row.stored = u.stored();
        row.active = u.active();
        row.pending = u.pending();
        if (changed) {
            row.known = true;
            row.record(nowMs);
            lastAnyChangeMs = nowMs;
        }
        return changed;
    }

    /** A finished row with the same key that gets a new serial keeps its place instead of appending. */
    private Row<K> reviveFinishedByKey(Update<K> u) {
        if (u.key() == null) {
            return null;
        }
        for (Row<K> r : order) {
            if (r.finished && u.key().equals(r.key)) {
                bySerial.remove(r.serial);
                r.serial = u.serial();
                bySerial.put(r.serial, r);
                return r;
            }
        }
        return null;
    }

    /**
     * Takes the server's change times, which cover the whole job, not only the time this screen was open.
     * A row the server has no times for has not changed since startMs. A change this client watched itself that
     * is newer than the server's time is kept (the server's answer may have been on its way).
     * truncated: the server's list was cut to fit its packet, so a missing row is left as it is.
     */
    public void applyServerTimes(Map<K, RowTimes> times, boolean truncated, long startMs, long serverLastAnyChangeMs) {
        long newest = serverLastAnyChangeMs;
        for (Row<K> r : order) {
            if (!r.finished && (!truncated || times.containsKey(r.key))) {
                RowTimes t = times.get(r.key);
                long serverMs = t != null ? t.lastChangeMs() : startMs;
                if (!r.known || serverMs > r.lastChangeMs) {
                    r.lastChangeMs = serverMs;
                }
                r.known = true;
                if (t != null) {
                    r.changeTimes.clear();
                    r.changeTimes.addAll(t.changeTimesMs());
                }
            }
            newest = Math.max(newest, r.lastChangeMs);
        }
        lastAnyChangeMs = newest;
    }

    /** One-off reorder (column click). Later updates never re-sort; new rows still append. */
    public void sortOnce(Comparator<Row<K>> comparator) {
        order.sort(comparator);
    }

    public void sortBySerial() {
        order.sort(Comparator.comparingLong(r -> r.serial));
    }
}
