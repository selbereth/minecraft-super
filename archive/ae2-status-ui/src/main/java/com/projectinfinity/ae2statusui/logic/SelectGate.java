package com.projectinfinity.ae2statusui.logic;

/**
 * Drops status packets that belong to the previously selected CPU.
 * AE2's selectCpu changes the client's selection at once, but the server keeps sending the old CPU's
 * updates until it handles the click, and then sends the new CPU's full status. Packets in between
 * would be applied to the new CPU's rows. After a click, only the full status that answers the last
 * click is let through, and everything after it.
 */
public final class SelectGate {
    /** Stop waiting when no full status arrives within this time after the last click. */
    public static final long TIMEOUT_MS = 3_000;

    private int awaiting;
    private long lastSelectMs;

    /** The user selected a different CPU. */
    public void selected(long nowMs) {
        awaiting++;
        lastSelectMs = nowMs;
    }

    /** True when a packet that arrived at nowMs belongs to the CPU now selected. */
    public boolean accept(boolean full, long nowMs) {
        if (awaiting > 0 && nowMs - lastSelectMs > TIMEOUT_MS) {
            awaiting = 0;
        }
        if (awaiting == 0) {
            return true;
        }
        if (full) {
            awaiting--;
            return awaiting == 0;
        }
        return false;
    }
}
