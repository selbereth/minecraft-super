package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** Session-long cache of job records. Cleared by the caller on disconnect. */
public final class JobHistory<K> {
    private static final long KEEP_MS = 6 * 3600_000L;
    private static final int MAX_RECORDS = 128;

    private final List<JobRecord<K>> records = new ArrayList<>();

    /** The record for this job, created fresh when no cached job is the same run. */
    public JobRecord<K> find(JobId<K> id, long nowMs) {
        return find(id, nowMs, List.of());
    }

    /** As {@link #find(JobId, long)}; records of the jobs in {@code running} are never pruned. */
    public JobRecord<K> find(JobId<K> id, long nowMs, Collection<JobId<K>> running) {
        for (JobRecord<K> r : records) {
            if (r.id != null && r.id.sameJob(id)) {
                r.lastTouchedMs = nowMs;
                return r;
            }
        }
        JobRecord<K> fresh = new JobRecord<>(id, nowMs);
        records.add(fresh);
        prune(nowMs, running);
        return fresh;
    }

    private void prune(long nowMs, Collection<JobId<K>> running) {
        List<JobRecord<K>> candidates = new ArrayList<>();
        for (JobRecord<K> r : records) {
            if (!isRunning(r, running)) {
                candidates.add(r);
            }
        }
        candidates.sort(Comparator.comparingLong(r -> r.lastTouchedMs));
        for (JobRecord<K> r : candidates) {
            if (nowMs - r.lastTouchedMs > KEEP_MS || records.size() > MAX_RECORDS) {
                records.remove(r);
            }
        }
    }

    private static <K> boolean isRunning(JobRecord<K> r, Collection<JobId<K>> running) {
        if (r.id == null) {
            return false;
        }
        for (JobId<K> id : running) {
            if (r.id.sameJob(id)) {
                return true;
            }
        }
        return false;
    }

    public int size() {
        return records.size();
    }

    public void clear() {
        records.clear();
    }
}
