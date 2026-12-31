package com.projectinfinity.ae2statusui.logic;

/** CPU-level stall classification, from the CPU list numbers AE2 syncs for every CPU. */
public final class CpuStall {
    /** Progress unchanged this long: amber. */
    public static final long AMBER_MS = 60_000;
    /** Progress unchanged this long: red. */
    public static final long RED_MS = 5 * 60_000;
    /** Immediate heuristic (no history needed): still at 0% after this much elapsed time. */
    public static final long NO_PROGRESS_ELAPSED_MS = 5 * 60_000;

    public enum State {
        IDLE,
        /** Progress moved recently. */
        OK,
        /** No progress for a minute or more. */
        SLOW,
        /** No progress for five minutes or more. */
        STALLED,
        /** 0% after a long elapsed time. */
        NO_PROGRESS
    }

    private CpuStall() {
    }

    public static State classify(boolean busy, float progress, long elapsedMs, long sinceProgressChangeMs) {
        if (!busy) {
            return State.IDLE;
        }
        if (progress <= 0f && elapsedMs >= NO_PROGRESS_ELAPSED_MS) {
            return State.NO_PROGRESS;
        }
        if (sinceProgressChangeMs >= RED_MS) {
            return State.STALLED;
        }
        if (sinceProgressChangeMs >= AMBER_MS) {
            return State.SLOW;
        }
        return State.OK;
    }
}
