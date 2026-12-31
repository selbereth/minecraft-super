package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class CalcProbeTest {
    private final AtomicLong clock = new AtomicLong();
    private final CalcProbe<String> probe = new CalcProbe<>(clock::get);

    @Test
    void nothingIsShownBeforeTheFirstAttempt() {
        probe.request("a");
        assertNull(probe.view());
    }

    @Test
    void busiestItemsComeFirstWithTheirPatternCounts() {
        probe.attempt(false, 10);
        for (int i = 0; i < 7; i++) {
            probe.request("item" + i);
        }
        for (int i = 0; i < 100; i++) {
            probe.request("dust");
            probe.craft("dust", 1);
        }
        probe.patterns("dust", 2);
        probe.patterns("dust", 1); // another node of the same item found fewer: the most is kept
        probe.publish();
        CalcProbe.View<String> v = probe.view();
        assertEquals(107, v.steps());
        assertEquals(CalcProbe.TOP, v.hot().size());
        assertEquals(new CalcProbe.Hot<>("dust", 100, 100, 2), v.hot().get(0));
        assertEquals(-1, v.hot().get(1).patterns()); // never crafted
    }

    @Test
    void anItemCraftedManyTimesRanksAboveWhatItIsAskedFor() {
        probe.attempt(false, 50);
        probe.request("stone"); // asked for once; two patterns, so crafted one at a time
        probe.patterns("stone", 2);
        for (int i = 0; i < 60; i++) {
            probe.craft("stone", 1);
        }
        for (int i = 0; i < 50; i++) {
            probe.request("cobble");
        }
        for (int i = 0; i < 10; i++) {
            probe.request("other");
        }
        probe.publish();
        assertEquals("stone", probe.view().hot().get(0).key());
    }

    @Test
    void attemptsAreCountedAndTheLastOneListsMissing() {
        probe.attempt(false, 64);
        probe.attempt(false, 32);
        probe.attempt(true, 64);
        CalcProbe.View<String> v = probe.view();
        assertEquals(3, v.attempt());
        assertEquals(64, v.attemptAmount());
        assertTrue(v.listingMissing());
    }

    @Test
    void stepsPublishOnlyWhenTheClockHasMovedOn() {
        probe.attempt(false, 1);
        for (int i = 0; i < CalcProbe.CHECK_EVERY; i++) {
            probe.request("x");
        }
        assertEquals(0, probe.view().steps()); // clock didn't move: no new view
        clock.addAndGet(CalcProbe.PUBLISH_NANOS);
        for (int i = 0; i < CalcProbe.CHECK_EVERY; i++) {
            probe.request("x");
        }
        assertEquals(2L * CalcProbe.CHECK_EVERY, probe.view().steps());
    }
}
