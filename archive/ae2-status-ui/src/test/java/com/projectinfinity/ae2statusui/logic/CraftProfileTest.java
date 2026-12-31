package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CraftProfileTest {
    private final CraftProfile day = new CraftProfile("2026-01-01");
    private long now = 1000;

    private ProfileJob job() {
        return new ProfileJob("out", 1, true, now);
    }

    private void run(ProfileJob job, int seconds, Set<String> out, Set<String> pending) {
        for (int i = 0; i < seconds; i++) {
            now += 1000;
            day.sample(job, out, pending, true, now);
        }
    }

    /** Pattern outputs, in order. */
    private static Map<String, Long> outputs(String first, String second) {
        Map<String, Long> out = new LinkedHashMap<>();
        out.put(first, 1L);
        out.put(second, 1L);
        return out;
    }

    private CraftProfile.Item item(String id) {
        return day.items.get(id);
    }

    @Test
    void soloAndSharedTime() {
        ProfileJob job = job();
        run(job, 10, Set.of("a"), Set.of());
        run(job, 10, Set.of("a", "b"), Set.of());
        assertEquals(10, item("a").soloSec, 1e-9);
        assertEquals(5, item("a").sharedSec, 1e-9);
        assertEquals(5, item("b").sharedSec, 1e-9);
        assertEquals(1, item("a").playerJobs);
        assertEquals(20, item("a").longestGapSec, 1e-9);
    }

    @Test
    void catalystsAndContainersAreNotRanked() {
        ProfileJob job = job();
        job.pattern(Map.of("crystal", 1L, "essence", 4L), outputs("tier2", "crystal"), Set.of("crystal"), 2, "m");
        job.pattern(Map.of("seed", 1L, "dirt", 1L), outputs("seed", "crop"), Set.of(), 1, null);
        job.verdict("crystal", PushWhy.BUSY, null);
        run(job, 5, Set.of("crystal", "seed", "crop"), Set.of());
        day.returned(job, "crystal", 1);
        assertNull(item("crystal"));
        assertNull(item("seed"));
        assertEquals(5, item("crop").soloSec, 1e-9);
        assertEquals(2, item("crop").pattern.size());
        assertTrue(day.machines.isEmpty(), "a returned catalyst is not something its machine made");
    }

    @Test
    void byproductsDoNotSplitTheProductsTime() {
        ProfileJob job = job();
        job.pattern(Map.of("ore", 1L), outputs("plate", "slag"), Set.of(), 1, "m");
        job.verdict("plate", PushWhy.BUSY, null);
        job.verdict("slag", PushWhy.BUSY, null);
        run(job, 10, Set.of("plate", "slag"), Set.of("plate", "slag"));
        assertEquals(10, item("plate").soloSec, 1e-9);
        assertEquals(10, item("plate").blockedSec.get("BUSY"), 1e-9);
        assertNull(item("slag"), "nothing charged to the byproduct");
        job.clearVerdicts();
        run(job, 5, Set.of("slag", "other"), Set.of());
        assertEquals(5, item("other").soloSec, 1e-9, "a byproduct that never came");
    }

    @Test
    void timeUpToTheEndIsCharged() {
        ProfileJob job = job();
        now += 500;
        day.sample(job, Set.of(), Set.of(), true, now);
        now += 400;
        day.returned(job, "a", 1);
        day.finished(job, true, Set.of(), now, "12:00");
        assertEquals(0.4, item("a").soloSec, 1e-9);
    }

    @Test
    void stalledOnlyItemSurvivesTrimming() {
        ProfileJob stuck = job();
        day.sample(stuck, Set.of(), Set.of(), true, now);
        run(stuck, 700, Set.of("stuck"), Set.of());
        for (int i = 0; i < 2000; i++) {
            run(job(), 1, Set.of("mod:item_" + i), Set.of());
        }
        assertEquals(0, item("stuck").soloSec, 1e-9);
        String json = day.toJson(List.of());
        assertTrue(json.length() < CraftProfile.MAX_CHARS, "length " + json.length());
        CraftProfile back = CraftProfile.fromJson(json);
        assertTrue(back.items.containsKey("stuck"));
        assertTrue(back.dropped.items > 0);
    }

    @Test
    void blockedByReason() {
        ProfileJob job = job();
        job.verdict("full", PushWhy.WONT_TAKE, null);
        job.verdict("waits", PushWhy.MISSING_INPUT, "full");
        job.verdict("odd", PushWhy.UNCHECKED, null);
        run(job, 3, Set.of("full", "odd"), Set.of("full", "waits", "odd"));
        assertEquals(3, item("full").blockedSec.get("WONT_TAKE"), 1e-9);
        assertEquals(3, item("waits").blockedSec.get("MISSING_INPUT"), 1e-9);
        assertEquals("full", item("waits").missing);
        assertTrue(item("odd").blockedSec.isEmpty(), "only capacity counts while some is out");
        run(job, 2, Set.of(), Set.of("odd"));
        assertEquals(2, item("odd").blockedSec.get("UNKNOWN"), 1e-9);
        assertEquals(3, item("full").blockedSec.get("WONT_TAKE"), 1e-9, "no longer pending or out");
    }

    @Test
    void stalledTimeLeavesTheRanking() {
        ProfileJob job = job();
        run(job, 5, Set.of("a"), Set.of());
        day.returned(job, "a", 4);
        job.verdict("a", PushWhy.BUSY, null);
        run(job, 700, Set.of("a"), Set.of());
        assertEquals(5, item("a").soloSec, 1e-9);
        assertTrue(item("a").blockedSec.isEmpty());
        assertEquals(700, item("a").stalledSec, 1e-6);
        assertEquals(4, item("a").made);
        assertEquals(700, CraftProfile.describe(job, "running", now, "12:00").stalledSec, 1e-6);
        day.returned(job, "a", 1);
        run(job, 2, Set.of("a"), Set.of());
        assertEquals(7, item("a").soloSec, 1e-9);
    }

    @Test
    void inactiveAndUnsampledTimeIsNotCharged() {
        ProfileJob job = job();
        now += 1000;
        day.sample(job, Set.of("a"), Set.of(), false, now);
        now += 3_600_000;
        day.sample(job, Set.of("a"), Set.of(), true, now);
        assertEquals(1, day.inactiveSec, 1e-9);
        assertEquals(CraftProfile.MAX_STEP_MS / 1000.0, item("a").soloSec, 1e-9);
    }

    @Test
    void machineSecondsCountOnceAcrossCpus() {
        ProfileJob one = job();
        ProfileJob two = job();
        one.pattern(Map.of(), Map.of("a", 1L), Set.of(), 1, "m");
        two.pattern(Map.of(), Map.of("a", 1L), Set.of(), 1, "m");
        for (int i = 0; i < 10; i++) {
            now += 500;
            day.sample(one, Set.of("a"), Set.of(), true, now);
            now += 500;
            day.sample(two, Set.of("a"), Set.of(), true, now);
        }
        day.returned(one, "a", 8);
        assertEquals(10, day.machines.get("m").busySec, 0.6);
        assertEquals(8, day.machines.get("m").made.get("a"));
        assertEquals(2, item("a").playerJobs);
    }

    @Test
    void keepsTheSlowestJobs() {
        for (int i = 1; i <= 25; i++) {
            day.finished(new ProfileJob("j" + i, 1, false, 0), i % 2 == 0, Set.of(), i * 1000L, "12:00");
        }
        assertEquals(20, day.slowJobs.size());
        assertEquals("j25", day.slowJobs.get(0).item);
        assertEquals("cancelled", day.slowJobs.get(0).result);
    }

    @Test
    void fileStaysSmallAndReloads() {
        for (int i = 0; i < 2000; i++) {
            ProfileJob job = job();
            job.pattern(Map.of(), Map.of("mod:item_" + i, 1L), Set.of(), 1,
                    "mod:machine minecraft:overworld " + i + " 1 1");
            now += 100_000;
            day.sample(job, Set.of("mod:item_" + i), Set.of(), true, now - 100_000 + 1000 + i);
        }
        ProfileJob job = job();
        run(job, 500, Set.of("worst"), Set.of());
        String json = day.toJson(List.of(CraftProfile.describe(job, "running", now, "12:00")));
        assertTrue(json.length() < CraftProfile.MAX_CHARS, "length " + json.length());
        CraftProfile back = CraftProfile.fromJson(json);
        assertEquals("worst", back.items.keySet().iterator().next());
        assertEquals(500, back.items.get("worst").soloSec, 1e-9);
        assertEquals(2001 - back.items.size(), back.dropped.items);
        assertTrue(back.items.size() > 20);
        assertTrue(back.runningJobs.isEmpty());
        ProfileJob next = job();
        now += 1000;
        back.sample(next, Set.of("worst"), Set.of(), true, now);
        assertEquals(501, back.items.get("worst").soloSec, 1e-9);
    }
}
