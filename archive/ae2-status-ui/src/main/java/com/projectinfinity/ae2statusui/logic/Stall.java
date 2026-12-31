package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Client-side stall diagnosis. Thresholds are constants on purpose (no config). */
public final class Stall {
    public static final long GREEN_MS = 10_000;
    public static final long AMBER_MS = 60_000;
    /** Rows unchanged for this long count as stuck (same as the red threshold). */
    public static final long STUCK_MS = AMBER_MS;
    /** Job-level banner appears after this long with no change anywhere. */
    public static final long JOB_STALL_MS = 60_000;
    public static final long HISTORY_MS = 5 * 60_000;
    public static final int TRICKLE_MIN_CHANGES = 3;

    public enum Status {
        /** Job-ended row (all counts went to zero). */
        DONE,
        /** Only Stored > 0, nothing to wait for. */
        STORED,
        /** First seen less than STUCK_MS ago and no change watched yet: the real age is unknown. */
        WATCHING,
        MOVING,
        OUT_IN_MACHINE,
        WAITING_TO_PUSH,
        TRICKLING
    }

    public enum Colour { GREEN, AMBER, RED }

    private Stall() {
    }

    public static Colour colour(long sinceChangeMs) {
        if (sinceChangeMs < GREEN_MS) {
            return Colour.GREEN;
        }
        return sinceChangeMs < AMBER_MS ? Colour.AMBER : Colour.RED;
    }

    public static <K> Status classify(Row<K> row, long nowMs) {
        if (row.finished) {
            return Status.DONE;
        }
        if (row.active == 0 && row.pending == 0) {
            return Status.STORED;
        }
        long since = nowMs - row.lastChangeMs;
        if (!row.known && since < STUCK_MS) {
            return Status.WATCHING;
        }
        if (since < GREEN_MS) {
            return Status.MOVING;
        }
        // Several changes recently but a gap now: slow burst pattern rather than a hard stall.
        if (row.changesInWindow(nowMs) >= TRICKLE_MIN_CHANGES && since < 2 * STUCK_MS) {
            return Status.TRICKLING;
        }
        if (since >= STUCK_MS) {
            return row.active > 0 ? Status.OUT_IN_MACHINE : Status.WAITING_TO_PUSH;
        }
        return Status.MOVING;
    }

    /**
     * True when the job has rows that wait on something (Crafting or Scheduled above zero) and nothing in it
     * changed for JOB_STALL_MS. Rows with only Stored are not waiting on anything and never count.
     */
    public static <K> boolean jobStalled(JobModel<K> model, long nowMs) {
        if (!model.hasWaitingRows()) {
            return false;
        }
        return nowMs - model.lastAnyChangeMs() >= JOB_STALL_MS;
    }

    /** Live rows that count as stuck, oldest change first. */
    public static <K> List<Row<K>> stuckRows(JobModel<K> model, long nowMs, int limit) {
        List<Row<K>> out = new ArrayList<>();
        for (Row<K> r : model.rows()) {
            if (!r.finished && (r.active > 0 || r.pending > 0) && nowMs - r.lastChangeMs >= STUCK_MS) {
                out.add(r);
            }
        }
        out.sort(Comparator.comparingLong(r -> r.lastChangeMs));
        return out.size() > limit ? new ArrayList<>(out.subList(0, limit)) : out;
    }
}
