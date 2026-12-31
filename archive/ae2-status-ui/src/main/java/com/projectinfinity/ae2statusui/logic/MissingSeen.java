package com.projectinfinity.ae2statusui.logic;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Keeps the missing items of failed calculations from flooding the log: a requester plans the same failing craft
 * many times a minute. Only the server thread touches it.
 */
public final class MissingSeen {
    private static final long REPEAT_NANOS = 600_000_000_000L; // 10 minutes

    private record Seen(String key, Set<String> missing) {
    }

    private final Map<Seen, Long> named = new HashMap<>();

    /** Whether to log this failure now: a new item-and-source and missing set, or one not named for a while. */
    public boolean isNews(String key, Set<String> missing, long nowNanos) {
        named.values().removeIf(at -> nowNanos - at >= REPEAT_NANOS);
        return named.putIfAbsent(new Seen(key, missing), nowNanos) == null;
    }
}
