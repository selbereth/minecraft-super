package com.projectinfinity.requesterbackoff;

import java.util.Objects;

/**
 * The retry delay of one request row: 10 s after the first failed plan, doubling up to 20 minutes. Real time, not
 * ticks, so a lagging server does not stretch it.
 */
public final class Backoff {
    private static final long FIRST_MS = 10_000;
    static final long MAX_MS = 20 * 60_000;

    private Object request;
    private int failures;
    private long failedAt;

    /** A plan for {@code request} came back with missing items. Returns the wait before the next try. */
    public long failed(Object request, long nowMs) {
        if (!Objects.equals(request, this.request)) {
            failures = 0;
            this.request = request;
        }
        failures = Math.min(failures + 1, 30);
        failedAt = nowMs;
        return delayMs();
    }

    /** Whether a new try must still wait. An edited request never waits. */
    public boolean waiting(Object request, long nowMs) {
        return failures > 0 && Objects.equals(request, this.request) && nowMs - failedAt < delayMs();
    }

    public void reset() {
        failures = 0;
        request = null;
    }

    private long delayMs() {
        return Math.min(MAX_MS, FIRST_MS << (failures - 1));
    }
}
