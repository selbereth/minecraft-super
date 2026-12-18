package com.projectinfinity.requesterbackoff;

import com.almostreliable.merequester.requester.RequesterBlockEntity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/** Server thread only. Not saved: after a restart every row starts again from the shortest delay. */
public final class Backoffs {
    private static final Map<RequesterBlockEntity, Map<Integer, Backoff>> ROWS = new WeakHashMap<>();

    private Backoffs() {
    }

    public static Backoff row(RequesterBlockEntity host, int slot) {
        return ROWS.computeIfAbsent(host, h -> new HashMap<>()).computeIfAbsent(slot, s -> new Backoff());
    }

    /** What the row asks for, so that any edit to it restarts the delay. */
    public static Object request(RequesterBlockEntity host, int slot) {
        var request = host.getRequests().get(slot);
        return List.of(String.valueOf(request.getKey()), request.getAmount(), request.getBatch());
    }
}
