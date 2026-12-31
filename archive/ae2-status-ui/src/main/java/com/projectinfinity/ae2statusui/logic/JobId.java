package com.projectinfinity.ae2statusui.logic;

/**
 * Identity of one crafting job, used to keep client-side history across CPU switches and screen reopens.
 * AE2's CPU serials are only unique inside one opened menu, so the identity is the job itself: output,
 * amount, CPU size and an estimate of when it started (now minus the CPU's elapsed time).
 */
public record JobId<K>(K key, long amount, long storage, int coProcessors, long startMs) {
    /** Start estimates jitter by the list sync interval; anything further apart is a different run. */
    public static final long START_TOLERANCE_MS = 20_000;

    public boolean sameJob(JobId<K> other) {
        return key.equals(other.key) && amount == other.amount && storage == other.storage
                && coProcessors == other.coProcessors
                && Math.abs(startMs - other.startMs) <= START_TOLERANCE_MS;
    }
}
