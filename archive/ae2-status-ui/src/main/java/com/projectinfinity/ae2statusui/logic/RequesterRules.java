package com.projectinfinity.ae2statusui.logic;

import java.util.List;
import org.jetbrains.annotations.Nullable;

/** The server's decisions about requester edits: range, bounds, stale edits, locks, free slots, rate. */
public final class RequesterRules {
    public static final int DEFAULT_RANGE = 0;
    public static final long MAX_KEEP = 1_000_000_000_000_000L;
    /** ME Requester's batch goes through a float, which is exact up to here. */
    public static final long MAX_BATCH = 16_777_216;
    public static final int EDIT_PACKETS = 20;
    public static final long EDIT_PERIOD_MS = 5_000;

    public enum Op {
        SET_ON, SET_KEEP, SET_BATCH, REMOVE, ADD
    }

    /** What happened to one entry of an edit. */
    public enum Code {
        OK, GONE, OUT_OF_RANGE, CHANGED, LOCKED, BAD_VALUE, NO_FREE_SLOT, DENIED, RATE_LIMITED, FAILED
    }

    public record Slot(boolean empty, RequesterStatus.Raw raw, long buffer) {
        /** A new request may go here. A removed one may still be calculating, or have items left to store. */
        public boolean free() {
            return empty && raw == RequesterStatus.Raw.IDLE && buffer == 0;
        }
    }

    /** @param eligible in range and online */
    public record Requester(long sortValue, boolean eligible, List<Slot> slots) {
    }

    /** @param requester index into the list given to {@link #firstFree} */
    public record Pick(int requester, int slot) {
    }

    private RequesterRules() {
    }

    /**
     * Whether a requester block counts as in range of the player at (px, py, pz). A range of 0 means any requester
     * on the network, in any dimension.
     */
    public static boolean inRange(int range, boolean sameDimension, double px, double py, double pz,
                                  int x, int y, int z) {
        if (range <= 0) {
            return true;
        }
        double dx = x + 0.5 - px;
        double dy = y + 0.5 - py;
        double dz = z + 0.5 - pz;
        return sameDimension && dx * dx + dy * dy + dz * dz <= (double) range * range;
    }

    public static boolean validKeep(long keep) {
        return keep >= 1 && keep <= MAX_KEEP;
    }

    public static boolean validBatch(long batch) {
        return batch >= 1 && batch <= MAX_BATCH;
    }

    /**
     * SET_ON, SET_KEEP or SET_BATCH. {@code current} is the value of that field now (0 or 1 for on/off);
     * {@code slotHash} is ignored for an empty slot.
     */
    public static Code checkSet(Op op, boolean empty, int slotHash, int sentHash, long current, long expectedOld,
                                long newValue) {
        if (empty || slotHash != sentHash || current != expectedOld) {
            return Code.CHANGED;
        }
        boolean valid = switch (op) {
            case SET_ON -> newValue == 0 || newValue == 1;
            case SET_KEEP -> validKeep(newValue);
            case SET_BATCH -> validBatch(newValue);
            default -> false;
        };
        return valid ? Code.OK : Code.BAD_VALUE;
    }

    public static Code checkRemove(boolean empty, int slotHash, int sentHash, RequesterStatus.Raw raw) {
        if (empty || slotHash != sentHash) {
            return Code.CHANGED;
        }
        return raw.locked() ? Code.LOCKED : Code.OK;
    }

    /** ADD into a named slot. For "first free", pick the slot with {@link #firstFree} and then check it here. */
    public static Code checkAdd(Slot slot, long keep, long batch) {
        if (!slot.empty()) {
            return Code.CHANGED;
        }
        if (!validKeep(keep) || !validBatch(batch)) {
            return Code.BAD_VALUE;
        }
        return slot.free() ? Code.OK : Code.NO_FREE_SLOT;
    }

    /** The first free slot of the eligible requesters, by sort value and then slot; null if there is none. */
    @Nullable
    public static Pick firstFree(List<Requester> requesters) {
        Pick best = null;
        for (int r = 0; r < requesters.size(); r++) {
            Requester requester = requesters.get(r);
            if (!requester.eligible() || best != null
                    && requesters.get(best.requester()).sortValue() <= requester.sortValue()) {
                continue;
            }
            for (int s = 0; s < requester.slots().size(); s++) {
                if (requester.slots().get(s).free()) {
                    best = new Pick(r, s);
                    break;
                }
            }
        }
        return best;
    }

    /** A token bucket: {@code capacity} takes at once, refilled evenly at that many per {@code periodMs}. */
    public static final class Bucket {
        private final int capacity;
        private final long periodMs;
        private double tokens;
        private long lastMs;

        public Bucket(int capacity, long periodMs) {
            this.capacity = capacity;
            this.periodMs = periodMs;
            tokens = capacity;
        }

        public boolean take(long nowMs) {
            tokens = Math.min(capacity, tokens + Math.max(0, nowMs - lastMs) * (double) capacity / periodMs);
            lastMs = nowMs;
            if (tokens < 1) {
                return false;
            }
            tokens--;
            return true;
        }
    }
}
