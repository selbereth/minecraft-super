package com.projectinfinity.ae2statusui.logic;

/**
 * Tracks one "Locate provider" click. ExtendedAE Plus's server handler always opens the provider's GUI and then
 * sends a highlight packet. Within a short window after our click we (a) suppress that one provider screen and
 * (b) consume that one highlight. Anything outside the window (a provider menu the player opened themselves) is
 * left alone.
 */
public final class LocateRequest {
    public static final long WINDOW_MS = 10_000;

    private long sinceMs;
    private boolean suppressPending;
    private boolean highlightPending;

    public void request(long nowMs) {
        sinceMs = nowMs;
        suppressPending = true;
        highlightPending = true;
    }

    /** True once, for the provider menu that opens because of our click. */
    public boolean takeSuppress(long nowMs) {
        if (suppressPending && nowMs - sinceMs <= WINDOW_MS) {
            suppressPending = false;
            return true;
        }
        if (nowMs - sinceMs > WINDOW_MS) {
            suppressPending = false;
        }
        return false;
    }

    /** True once, for the highlight packet that answers our click. */
    public boolean takeHighlight(long nowMs) {
        if (highlightPending && nowMs - sinceMs <= WINDOW_MS) {
            highlightPending = false;
            return true;
        }
        if (nowMs - sinceMs > WINDOW_MS) {
            highlightPending = false;
        }
        return false;
    }
}
