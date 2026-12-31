package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.projectinfinity.ae2statusui.logic.JobModel.Update;
import java.util.List;
import org.junit.jupiter.api.Test;

class HistoryTest {
    private static Update<String> u(long serial, String key, long stored, long active, long pending) {
        return new Update<>(serial, key, stored, active, pending);
    }

    private static JobId<String> id(String key, long amount, long startMs) {
        return new JobId<>(key, amount, 2048, 768, startMs);
    }

    private static Row<String> row(JobRecord<String> r, String key) {
        return r.model.rows().stream().filter(x -> x.key.equals(key)).findFirst().orElseThrow();
    }

    @Test
    void rowHistorySurvivesCpuSwitchSerialRenumberingAndReopen() {
        JobHistory<String> history = new JobHistory<>();
        JobRecord<String> job = history.find(id("soul_sand", 1000, 1_000_000), 1_000_000);
        job.applyStatus(true, 5, 100, 1000, List.of(u(1, "sand", 0, 0, 1024), u(2, "soul", 0, 5, 0)), 1_001_000);
        // "soul" changes later, "sand" does not.
        job.applyStatus(false, 5, 100, 1000, List.of(u(2, null, 0, 4, 0)), 1_061_000);
        assertEquals(1_001_000, row(job, "sand").lastChangeMs);
        assertEquals(1_061_000, row(job, "soul").lastChangeMs);

        // The user switches to another CPU: a different job gets its own record.
        JobRecord<String> other = history.find(id("gravel", 1000, 900_000), 1_100_000);
        assertNotSame(job, other);
        other.applyStatus(true, 0, 0, 0, List.of(u(1, "flint", 0, 1, 0)), 1_100_000);

        // ...and back, much later. Same job (start estimate jitters by ~1 s), same record.
        // The server renumbered serials (swapped), numbers are unchanged.
        JobRecord<String> back = history.find(id("soul_sand", 1000, 1_000_800), 1_400_000);
        assertSame(job, back);
        back.applyStatus(true, 5, 100, 1000, List.of(u(1, "soul", 0, 4, 0), u(2, "sand", 0, 0, 1024)), 1_400_000);
        assertEquals(1_001_000, row(back, "sand").lastChangeMs, "unchanged row keeps its old change time");
        assertEquals(1_061_000, row(back, "soul").lastChangeMs);
        assertEquals(List.of("sand", "soul"), back.model.rows().stream().map(r -> r.key).toList(),
                "order stays as first seen, not the new serials");
        assertEquals(2, row(back, "sand").serial);

        // A number that really changed does reset the change time.
        back.applyStatus(false, 5, 100, 1000, List.of(u(2, null, 0, 0, 1000)), 1_410_000);
        assertEquals(1_410_000, row(back, "sand").lastChangeMs);
    }

    @Test
    void rowsMissingFromFullUpdateBecomeFinishedNotRemoved() {
        JobRecord<String> job = new JobHistory<String>().find(id("x", 1, 0), 0);
        job.applyStatus(true, 0, 0, 0, List.of(u(1, "a", 0, 1, 0), u(2, "b", 0, 1, 0)), 1000);
        job.applyStatus(true, 0, 0, 0, List.of(u(1, "b", 0, 1, 0)), 2000);
        assertEquals(2, job.model.rows().size());
        assertTrue(row(job, "a").finished);
        assertEquals(1_000, row(job, "b").lastChangeMs);
    }

    @Test
    void newRunOfSameJobOnSameCpuStartsFresh() {
        JobHistory<String> history = new JobHistory<>();
        JobRecord<String> first = history.find(id("soul_sand", 1000, 1_000_000), 1_000_000);
        first.applyStatus(true, 0, 0, 0, List.of(u(1, "a", 0, 1, 0)), 1_000_500);
        // Same output, amount and CPU size but started two minutes later: a new job.
        JobRecord<String> second = history.find(id("soul_sand", 1000, 1_120_000), 1_120_000);
        assertNotSame(first, second);
        assertTrue(second.model.isEmpty());
        // Different amount on the same CPU: also new.
        assertNotSame(first, history.find(id("soul_sand", 2000, 1_000_000), 1_130_000));
    }

    @Test
    void runningJobSurvivesManyShortJobsFillingTheHistory() {
        JobHistory<String> history = new JobHistory<>();
        JobId<String> longJob = id("heu_ox", 100, 0);
        JobRecord<String> rec = history.find(longJob, 0, List.of());
        // Hundreds of short repeating jobs (sand, gravel) start while the long job keeps running.
        for (int i = 1; i <= 300; i++) {
            history.find(id("sand", 1000, i * 60_000L), i * 1_000L, List.of(longJob));
        }
        assertSame(rec, history.find(longJob, 400_000, List.of(longJob)),
                "a job that is still running keeps its record");
        assertTrue(history.size() <= 128);
    }

    @Test
    void historyIsDroppedOnClear() {
        JobHistory<String> history = new JobHistory<>();
        JobRecord<String> a = history.find(id("a", 1, 0), 0);
        history.clear();
        assertNotSame(a, history.find(id("a", 1, 0), 10));
        assertEquals(1, history.size());
    }

    @Test
    void cpuLevelStallClassification() {
        long min = 60_000;
        assertEquals(CpuStall.State.IDLE, CpuStall.classify(false, 0f, 0, 0));
        // No history needed: 0% after 5 minutes.
        assertEquals(CpuStall.State.NO_PROGRESS, CpuStall.classify(true, 0f, 5 * min, 0));
        assertEquals(CpuStall.State.OK, CpuStall.classify(true, 0f, 4 * min, 0));
        // Progress based.
        assertEquals(CpuStall.State.OK, CpuStall.classify(true, 0.4f, 90 * min, 59_999));
        assertEquals(CpuStall.State.SLOW, CpuStall.classify(true, 0.4f, 90 * min, 60_000));
        assertEquals(CpuStall.State.SLOW, CpuStall.classify(true, 0.4f, 90 * min, 5 * min - 1));
        assertEquals(CpuStall.State.STALLED, CpuStall.classify(true, 0.4f, 90 * min, 5 * min));
    }

    @Test
    void cpuProgressTrackingNeedsRealChangeAndSurvivesReopen() {
        JobHistory<String> history = new JobHistory<>();
        JobRecord<String> rec = history.find(id("a", 1, 0), 0);
        rec.observeProgress(0.10f, 1_000);
        rec.observeProgress(0.10f, 70_000);
        assertEquals(1_000, rec.progressChangeMs, "same progress value is not a change");
        assertEquals(CpuStall.State.SLOW,
                CpuStall.classify(true, rec.lastProgress, 80_000, 70_000 - rec.progressChangeMs + 1_000));
        // Screen closed and reopened ten minutes later: same record, same progress -> still stuck since 1 s.
        JobRecord<String> again = history.find(id("a", 1, 500), 700_000);
        assertSame(rec, again);
        again.observeProgress(0.10f, 700_000);
        assertEquals(CpuStall.State.STALLED,
                CpuStall.classify(true, again.lastProgress, 700_000, 700_000 - again.progressChangeMs));
        // Progress moved: back to OK.
        again.observeProgress(0.11f, 701_000);
        assertEquals(CpuStall.State.OK,
                CpuStall.classify(true, again.lastProgress, 701_000, 701_000 - again.progressChangeMs));
    }

    private static final long NANOS = 1_000_000L; // ms to ns

    @Test
    void reopenWithUnchangedValuesKeepsOldTimestampAsLowerBound() {
        JobHistory<String> history = new JobHistory<>();
        JobRecord<String> rec = history.find(id("a", 1, 0), 0);
        rec.observeProgress(0.30f, 100_000 * NANOS, 100_000);
        rec.observeProgress(0.30f, 101_000 * NANOS, 101_000);
        assertEquals(100_000, rec.progressChangeMs);
        // Screen closed for 20 minutes, reopened: same progress P, job age advanced by the same 20 minutes.
        long reopen = 101_000 + 20 * 60_000;
        JobRecord<String> again = history.find(id("a", 1, 300), reopen);
        assertSame(rec, again);
        again.observeProgress(0.30f, (101_000 + 20 * 60_000) * NANOS, reopen);
        assertEquals(100_000, again.progressChangeMs, "old wall-clock time kept, includes the closed time");
        assertTrue(again.isLowerBound(again.progressChangeMs));
        long since = reopen - again.progressChangeMs;
        // Gap time counts immediately, no 60 s wait after reopening.
        assertEquals(CpuStall.State.STALLED, CpuStall.classify(true, 0.30f, reopen, since));
    }

    @Test
    void reopenWithChangedValuesResetsTimestamp() {
        JobHistory<String> history = new JobHistory<>();
        JobRecord<String> rec = history.find(id("a", 1, 0), 0);
        rec.observeProgress(0.30f, 100_000 * NANOS, 100_000);
        long reopen = 100_000 + 20 * 60_000;
        JobRecord<String> again = history.find(id("a", 1, 0), reopen);
        again.observeProgress(0.35f, (100_000 + 20 * 60_000) * NANOS, reopen);
        assertEquals(reopen, again.progressChangeMs);
        assertEquals(CpuStall.State.OK, CpuStall.classify(true, 0.35f, reopen, 0));
    }

    @Test
    void zeroPercentWithAgeOverFiveMinutesIsRedOnFirstSight() {
        JobRecord<String> fresh = new JobHistory<String>().find(id("a", 1, 0), 10_000_000);
        long age = 6 * 60_000;
        fresh.observeProgress(0f, age * NANOS, 10_000_000);
        // First sight: no history at all (since = 0), the job age alone decides.
        assertEquals(CpuStall.State.NO_PROGRESS,
                CpuStall.classify(true, fresh.lastProgress, age, 10_000_000 - fresh.progressChangeMs));
    }

    @Test
    void jobAgeGoingBackwardsMeansDifferentJob() {
        JobRecord<String> rec = new JobHistory<String>().find(id("a", 1, 0), 0);
        rec.observeProgress(0.5f, 600_000 * NANOS, 600_000);
        rec.observeProgress(0.5f, 10_000 * NANOS, 700_000); // age restarted: not the same job
        assertEquals(700_000, rec.progressChangeMs);
    }
}
