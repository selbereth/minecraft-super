package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.projectinfinity.ae2statusui.logic.JobModel.Update;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The server-side clock and how a client takes its times. */
class ServerTimesTest {
    private static Update<String> u(long serial, String key, long stored, long active, long pending) {
        return new Update<>(serial, key, stored, active, pending);
    }

    @Test
    void clockSeesYoungJobFromItsStart() {
        Object job = new Object();
        RowClock<String> young = new RowClock<>(job, 3_000, 100_000);
        assertTrue(young.exactStart);
        assertEquals(97_000, young.startMs);
        RowClock<String> old = new RowClock<>(job, 3_600_000, 100_000);
        assertFalse(old.exactStart);
        assertEquals(100_000, old.startMs); // only known since the clock started
    }

    @Test
    void clockKeepsRecentChangesAndProgress() {
        RowClock<String> c = new RowClock<>(new Object(), 0, 0);
        c.remaining(100, 0);
        for (int i = 0; i < 40; i++) {
            c.changed("a", i * 1000L);
        }
        c.remaining(100, 40_000); // same number: not progress
        assertEquals(0, c.progressChangeMs());
        c.remaining(99, 41_000);
        assertEquals(41_000, c.progressChangeMs());
        RowClock.Entry a = c.entries(41_000).get("a");
        assertEquals(39_000, a.lastChangeMs);
        assertEquals(RowClock.MAX_CHANGES, a.changes.size());
        // Ten minutes later the change times are out of the history window; the last change stays.
        RowClock.Entry later = c.entries(39_000 + 10 * 60_000).get("a");
        assertEquals(0, later.changes.size());
        assertEquals(39_000, later.lastChangeMs);
    }

    @Test
    void serverTimesReplaceFirstSightings() {
        JobRecord<String> rec = JobRecord.anonymous(0);
        // Screen opened at 600 s: AE2's full status, so both rows are first sightings.
        rec.applyStatus(true, 0, 10, 10, List.of(u(1, "a", 0, 5, 0), u(2, "b", 0, 0, 7)), 600_000);
        assertFalse(rec.model.rows().get(0).known);
        // The server: job seen from its start at 0, "a" last changed at 100 s, "b" never.
        rec.applyServerTimes(0, true, 100_000, 50_000,
                Map.of("a", new RowTimes(100_000, List.of(90_000L, 100_000L))), false, 600_500);
        Row<String> a = rec.model.rows().get(0);
        Row<String> b = rec.model.rows().get(1);
        assertTrue(a.known);
        assertEquals(100_000, a.lastChangeMs);
        assertEquals(2, a.changeTimes.size());
        assertEquals(0, b.lastChangeMs);
        assertEquals(Stall.Status.OUT_IN_MACHINE, Stall.classify(a, 600_500));
        assertEquals(Stall.Status.WAITING_TO_PUSH, Stall.classify(b, 600_500));
        assertTrue(Stall.jobStalled(rec.model, 600_500));
        assertFalse(rec.isLowerBound(b.lastChangeMs)); // the server saw the job start
        assertEquals(50_000, rec.progressChangeMs);
    }

    @Test
    void oldJobTimesAreLowerBounds() {
        JobRecord<String> rec = JobRecord.anonymous(0);
        rec.applyStatus(true, 0, 10, 10, List.of(u(1, "a", 0, 5, 0)), 600_000);
        // The server only started watching at 200 s (restart): an unchanged row is "at least" that old.
        rec.applyServerTimes(200_000, false, 200_000, 200_000, Map.of(), false, 600_000);
        Row<String> a = rec.model.rows().get(0);
        assertEquals(200_000, a.lastChangeMs);
        assertTrue(rec.isLowerBound(a.lastChangeMs));
    }

    @Test
    void newerChangeWatchedHereIsKept() {
        JobRecord<String> rec = JobRecord.anonymous(0);
        rec.applyStatus(true, 0, 10, 10, List.of(u(1, "a", 0, 5, 0)), 0);
        rec.applyStatus(false, 9, 10, 10, List.of(u(1, null, 0, 4, 0)), 10_000); // watched change
        rec.applyServerTimes(0, true, 9_000, 9_000, Map.of("a", new RowTimes(9_000, List.of(9_000L))), false, 10_100);
        assertEquals(10_000, rec.model.rows().get(0).lastChangeMs);
        assertEquals(10_000, rec.model.lastAnyChangeMs());
    }

    @Test
    void freshServerTimesWinOverOwnProgressTracking() {
        JobRecord<String> rec = JobRecord.anonymous(0);
        rec.applyServerTimes(0, true, 0, 5_000, null, false, 100_000);
        // Screen reopened after a gap: without server times this would restart the sighting at 101 s.
        rec.observeProgress(0.5f, 101_000_000_000L, 101_000);
        assertEquals(5_000, rec.progressChangeMs);
        assertFalse(rec.isLowerBound(5_000));
        // The server stops answering: our own tracking takes over again.
        rec.observeProgress(0.6f, 200_000_000_000L, 200_000);
        assertEquals(200_000, rec.progressChangeMs);
    }

    @Test
    void takenOutAndPutBackIsNoChange() {
        // AE2 reports a waiting task's inputs every tick (taken out, put back): same amounts, not a change.
        RowClock<String> c = new RowClock<>(new Object(), 0, 0);
        c.observe("iron", 63, 0, 0);
        for (long t = 1_000; t <= 120_000; t += 50) {
            c.observe("iron", 63, 0, t);
        }
        assertEquals(0, c.entries(120_000).get("iron").lastChangeMs);
        assertEquals(0, c.lastAnyChangeMs());
        c.observe("iron", 64, 0, 121_000);
        assertEquals(121_000, c.entries(121_000).get("iron").lastChangeMs);
    }

    @Test
    void oldJobFirstReportIsOnlyABaseline() {
        // Watching starts mid-job: the first amounts seen are not a change we watched.
        RowClock<String> c = new RowClock<>(new Object(), 3_600_000, 0);
        c.observe("iron", 63, 0, 5_000);
        assertFalse(c.entries(5_000).containsKey("iron"));
        c.observe("iron", 10, 0, 6_000);
        assertEquals(6_000, c.entries(6_000).get("iron").lastChangeMs);
    }

    @Test
    void cutListLeavesMissingRowsAlone() {
        JobRecord<String> rec = JobRecord.anonymous(0);
        rec.applyStatus(true, 0, 10, 10, List.of(u(1, "a", 0, 5, 0), u(2, "b", 0, 0, 7)), 600_000);
        rec.applyServerTimes(0, true, 100_000, 0, Map.of("a", new RowTimes(100_000, List.of())), true, 600_000);
        assertEquals(100_000, rec.model.rows().get(0).lastChangeMs);
        Row<String> b = rec.model.rows().get(1);
        assertFalse(b.known); // not "unchanged since the start": the server's list was cut
        assertEquals(600_000, b.lastChangeMs);
    }

    @Test
    void reselectDiffIsNotAWatchedChange() {
        JobRecord<String> rec = JobRecord.anonymous(0);
        rec.applyStatus(true, 0, 10, 10, List.of(u(1, "a", 0, 5, 0)), 0);
        rec.applyStatus(false, 9, 10, 10, List.of(u(1, null, 0, 4, 0)), 1_000); // watched
        // Another CPU was selected for a while; coming back, AE2 sends everything again with new numbers.
        rec.applyStatus(true, 8, 10, 10, List.of(u(7, "a", 0, 2, 0)), 500_000);
        assertFalse(rec.model.rows().get(0).known);
        // So the server's time wins, as for a first sighting.
        rec.applyServerTimes(0, true, 300_000, 0, Map.of("a", new RowTimes(300_000, List.of())), false, 500_100);
        assertEquals(300_000, rec.model.rows().get(0).lastChangeMs);
    }
}