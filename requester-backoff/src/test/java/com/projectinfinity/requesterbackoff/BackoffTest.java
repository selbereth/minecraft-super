package com.projectinfinity.requesterbackoff;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BackoffTest {
    @Test
    void doublesUpToTwentyMinutes() {
        var backoff = new Backoff();
        long[] expected = {10, 20, 40, 80, 160, 320, 640, 1200, 1200};
        for (long seconds : expected) assertEquals(seconds * 1000, backoff.failed("a", 0));
        for (int i = 0; i < 100; i++) assertEquals(Backoff.MAX_MS, backoff.failed("a", 0));
    }

    @Test
    void waitsUntilTheDelayPasses() {
        var backoff = new Backoff();
        assertFalse(backoff.waiting("a", 0));
        backoff.failed("a", 1000);
        assertTrue(backoff.waiting("a", 10_999));
        assertFalse(backoff.waiting("a", 11_000));
    }

    @Test
    void editOrSuccessStartsAgain() {
        var backoff = new Backoff();
        backoff.failed("a", 0);
        backoff.failed("a", 0);
        assertFalse(backoff.waiting("b", 1));
        assertEquals(10_000, backoff.failed("b", 0));
        backoff.reset();
        assertFalse(backoff.waiting("b", 1));
        assertEquals(10_000, backoff.failed("b", 0));
    }
}
