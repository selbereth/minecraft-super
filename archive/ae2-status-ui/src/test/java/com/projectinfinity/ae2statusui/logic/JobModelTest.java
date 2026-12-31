package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.projectinfinity.ae2statusui.logic.JobModel.Update;
import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.Test;

class JobModelTest {
    private static Update<String> u(long serial, String key, long stored, long active, long pending) {
        return new Update<>(serial, key, stored, active, pending);
    }

    private static List<String> keys(JobModel<String> m) {
        return m.rows().stream().map(r -> r.key).toList();
    }

    @Test
    void fullUpdateOrdersBySerialAndIncrementalAppends() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 10, List.of(u(3, "c", 0, 5, 0), u(1, "a", 0, 1, 0), u(2, "b", 0, 0, 7)), 0);
        assertEquals(List.of("a", "b", "c"), keys(m));
        // Counts change a lot on "c" and a new row appears: nothing moves, new row is last.
        m.apply(false, 9, List.of(u(3, null, 4, 100, 0), u(4, "d", 0, 0, 1)), 1000);
        assertEquals(List.of("a", "b", "c", "d"), keys(m));
        assertEquals(100, m.rows().get(2).active);
    }

    @Test
    void finishedRowsStayUntilJobEnds() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 2, List.of(u(1, "a", 0, 1, 0), u(2, "b", 0, 1, 0)), 0);
        m.apply(false, 1, List.of(u(1, null, 0, 0, 0)), 1000);
        assertEquals(List.of("a", "b"), keys(m));
        assertTrue(m.rows().get(0).finished);
        assertFalse(m.rows().get(1).finished);
        assertEquals(Stall.Status.DONE, Stall.classify(m.rows().get(0), 2000));
        // Last row finishes: all finished, rows still there (greyed).
        m.apply(false, 0, List.of(u(2, null, 0, 0, 0)), 2000);
        assertEquals(2, m.rows().size());
        assertFalse(m.hasLiveRows());
        // A new live row arrives: new job, old rows dropped.
        m.apply(false, 5, List.of(u(9, "z", 0, 0, 5)), 3000);
        assertEquals(List.of("z"), keys(m));
    }

    @Test
    void sortOnlyOnRequest() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 0, List.of(u(1, "a", 0, 1, 0), u(2, "b", 0, 9, 0)), 0);
        m.sortOnce(Comparator.comparingLong((Row<String> r) -> r.active).reversed());
        assertEquals(List.of("b", "a"), keys(m));
        m.apply(false, 0, List.of(u(1, null, 0, 50, 0), u(3, "c", 0, 1, 0)), 100);
        assertEquals(List.of("b", "a", "c"), keys(m));
        m.sortBySerial();
        assertEquals(List.of("a", "b", "c"), keys(m));
    }

    @Test
    void classifyStallStatuses() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 0, List.of(u(1, "out", 0, 4, 0), u(2, "wait", 0, 0, 4), u(3, "idle", 8, 0, 0)), 0);
        Row<String> out = m.rows().get(0);
        Row<String> wait = m.rows().get(1);
        Row<String> idle = m.rows().get(2);
        // Rows first seen in a full update: no change watched yet, so not "Moving".
        assertEquals(Stall.Status.WATCHING, Stall.classify(out, 5_000));
        assertEquals(Stall.Status.STORED, Stall.classify(idle, 500_000));
        assertEquals(Stall.Status.WATCHING, Stall.classify(out, 30_000));
        assertFalse(out.known);
        // A row appearing in an incremental update is a watched change.
        m.apply(false, 0, List.of(u(4, "fresh", 0, 2, 0)), 0);
        assertTrue(m.rows().get(3).known);
        assertEquals(Stall.Status.MOVING, Stall.classify(m.rows().get(3), 5_000));
        assertEquals(Stall.Status.OUT_IN_MACHINE, Stall.classify(out, 61_000));
        assertEquals(Stall.Status.WAITING_TO_PUSH, Stall.classify(wait, 61_000));
        assertEquals(Stall.Colour.GREEN, Stall.colour(9_999));
        assertEquals(Stall.Colour.AMBER, Stall.colour(10_000));
        assertEquals(Stall.Colour.RED, Stall.colour(60_000));
    }

    @Test
    void firstSeenRowsBecomeKnownOnTheirFirstWatchedChange() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 0, List.of(u(1, "out", 0, 4, 0)), 0);
        Row<String> out = m.rows().get(0);
        // The same numbers in a later full update are not a change.
        m.apply(true, 0, List.of(u(1, "out", 0, 4, 0)), 20_000);
        assertFalse(out.known);
        assertEquals(0, out.lastChangeMs);
        // Still unknown after a minute: the real age is at least that, so it is stuck.
        assertEquals(Stall.Status.OUT_IN_MACHINE, Stall.classify(out, 61_000));
        m.apply(false, 0, List.of(u(1, null, 0, 3, 0)), 62_000);
        assertTrue(out.known);
        assertEquals(Stall.Status.MOVING, Stall.classify(out, 63_000));
    }

    @Test
    void tricklingAndJobStall() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 100, List.of(u(1, "t", 0, 10, 0)), 0);
        m.apply(false, 100, List.of(u(1, null, 0, 9, 0)), 20_000);
        m.apply(false, 100, List.of(u(1, null, 0, 8, 0)), 40_000);
        Row<String> t = m.rows().get(0);
        // 3 changes in window, 25 s since the last one: trickling, not stuck.
        assertEquals(Stall.Status.TRICKLING, Stall.classify(t, 65_000));
        assertFalse(Stall.jobStalled(m, 65_000));
        assertTrue(Stall.jobStalled(m, 100_001));
        assertEquals(1, Stall.stuckRows(m, 100_001, 5).size());
        // A change in remaining count alone resets the job-level stall timer.
        m.apply(false, 99, List.of(), 100_000);
        assertFalse(Stall.jobStalled(m, 130_000));
    }

    @Test
    void storedOnlyRowsNeverCountAsStuckOrStalled() {
        JobModel<String> m = new JobModel<>();
        // "In stock" rows: nothing crafting, nothing scheduled, only stored.
        m.apply(true, 10, List.of(u(1, "liquid_oxygen", 5000, 0, 0), u(2, "liquid_uranium", 800, 0, 0)), 0);
        long later = 10 * 60_000;
        assertEquals(Stall.Status.STORED, Stall.classify(m.rows().get(0), later));
        assertFalse(Stall.jobStalled(m, later), "stored-only rows are not waiting on anything");
        assertTrue(Stall.stuckRows(m, later, 5).isEmpty());
        // Add a real waiting row: now the job can stall, and only that row is listed as stuck.
        m.apply(false, 10, List.of(u(3, "plate", 0, 4, 0)), later);
        assertFalse(Stall.jobStalled(m, later + 30_000));
        assertTrue(Stall.jobStalled(m, later + 61_000));
        List<Row<String>> stuck = Stall.stuckRows(m, later + 61_000, 5);
        assertEquals(1, stuck.size());
        assertEquals("plate", stuck.get(0).key);
        // Once the waiting row is done, the remaining stored rows never trigger the banner.
        m.apply(false, 0, List.of(u(3, null, 0, 0, 0)), later + 70_000);
        assertFalse(Stall.jobStalled(m, later + 10 * 60_000));
    }

    @Test
    void sparklineHistoryIsBounded() {
        JobModel<String> m = new JobModel<>();
        m.apply(true, 0, List.of(u(1, "a", 0, 1, 0)), 0);
        for (int i = 1; i < 2000; i++) {
            m.apply(false, 0, List.of(u(1, null, 0, 1 + i, 0)), i * 1000L);
        }
        assertTrue(m.rows().get(0).samples.size() <= 512);
        assertTrue(m.rows().get(0).changesInWindow(1999_000L) <= 301);
    }
}
