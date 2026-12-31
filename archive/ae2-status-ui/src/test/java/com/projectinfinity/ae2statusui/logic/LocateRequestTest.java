package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LocateRequestTest {
    @Test
    void providerMenuOpenedByThePlayerIsNeverSuppressed() {
        LocateRequest r = new LocateRequest();
        assertFalse(r.takeSuppress(1_000));
        assertFalse(r.takeHighlight(1_000));
    }

    @Test
    void suppressesExactlyOneProviderScreenAfterOurClick() {
        LocateRequest r = new LocateRequest();
        r.request(1_000);
        assertTrue(r.takeSuppress(1_300));
        // A second provider menu (opened by the player right after) is left alone.
        assertFalse(r.takeSuppress(1_800));
        // The highlight is tracked independently of the screen.
        assertTrue(r.takeHighlight(1_900));
        assertFalse(r.takeHighlight(2_000));
    }

    @Test
    void requestExpiresAfterTheWindow() {
        LocateRequest r = new LocateRequest();
        r.request(0);
        assertFalse(r.takeSuppress(LocateRequest.WINDOW_MS + 1));
        assertFalse(r.takeHighlight(LocateRequest.WINDOW_MS + 1));
        // A new click starts a fresh window.
        r.request(50_000);
        assertTrue(r.takeSuppress(50_100));
    }
}
