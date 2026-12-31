package com.projectinfinity.ae2statusui.logic;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One day's totals of where autocrafting time goes, per item and per machine, and the file they are kept in. The
 * fields are the file's JSON. Pure data (Gson only), so it can be unit tested.
 */
public final class CraftProfile {
    /** The file stays under this many characters, so it can be read in one go. */
    public static final int MAX_CHARS = 60_000;
    /** No return anywhere in a job for longer than this: the time counts as stalled. */
    public static final long STALL_MS = 10 * 60_000;
    /** The most one sample counts, so time a CPU was not ticked (unloaded chunk) is left out. */
    public static final long MAX_STEP_MS = 10_000;
    private static final int SLOW_JOBS = 20;
    private static final int RUNNING_JOBS = 10;
    private static final int MADE_PER_MACHINE = 8;
    private static final int STALLED_KEPT = 10;

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(Double.class, rounded())
            .registerTypeAdapter(double.class, rounded())
            .disableHtmlEscaping()
            .create();

    public String date;
    public Map<String, String> legend = legend();
    public Cost profiler = new Cost();
    public double inactiveSec;
    public Dropped dropped = new Dropped();
    public List<SlowJob> slowJobs = new ArrayList<>();
    public List<SlowJob> runningJobs = new ArrayList<>();
    public Map<String, Item> items = new LinkedHashMap<>();
    public Map<String, Machine> machines = new LinkedHashMap<>();

    public static final class Item {
        public double soloSec;
        public double sharedSec;
        public double stalledSec;
        public Map<String, Double> blockedSec = new LinkedHashMap<>();
        public int playerJobs;
        public int requesterJobs;
        public long made;
        public double longestGapSec;
        public int providers;
        public String missing;
        public List<String> pattern;
        public String machine;
    }

    public static final class Machine {
        public double busySec;
        public Map<String, Long> made = new LinkedHashMap<>();
        private transient long busyUntilMs;
    }

    public static final class SlowJob {
        public String item;
        public long amount;
        public double sec;
        public String result;
        public String by;
        public double stalledSec;
        public double inactiveSec;
        public String waitedOn;
        public double waitedOnSec;
        public String ended;
    }

    /** The profiler's own cost to the server thread. */
    public static final class Cost {
        public double totalMs;
        public double maxMs;
        public long samples;
        public long diagnoses;
        public double diagnosisMs;
        public double diagnosisMaxMs;
        public long writes;
        public double writeMaxMs;
    }

    public static final class Dropped {
        public int items;
        public int machines;
    }

    public CraftProfile() {
    }

    public CraftProfile(String date) {
        this.date = date;
    }

    /** The item's totals, created if needed, with this job counted once. */
    private Item touch(ProfileJob job, String id) {
        if (!date.equals(job.day)) {
            job.day = date;
            job.counted.clear();
            job.sinceReturn.clear();
        }
        Item item = items.computeIfAbsent(id, k -> new Item());
        if (job.counted.add(id)) {
            if (job.player) {
                item.playerJobs++;
            } else {
                item.requesterJobs++;
            }
        }
        if (item.pattern == null) {
            item.pattern = job.inputsOf(id);
        }
        item.providers = Math.max(item.providers, job.providersOf(id));
        // The machine of the pattern shown, not of whichever recipe was seen last.
        if (item.machine == null && item.pattern != null && item.pattern.equals(job.inputsOf(id))) {
            item.machine = job.machines.get(id);
        }
        return item;
    }

    /** Counts the job for an item it has a pattern for, before any time is charged to it. */
    public void involve(ProfileJob job, String id) {
        touch(job, id);
    }

    /**
     * Charges the time since the job's last sample.
     *
     * @param out     items the job is waiting to get back from machines
     * @param pending items the job still has crafts to send for
     * @param active  false while the CPU is off or the job is suspended
     */
    public void sample(ProfileJob job, Set<String> out, Set<String> pending, boolean active, long nowMs) {
        long dt = Math.max(0, Math.min(nowMs - job.lastSampleMs, MAX_STEP_MS));
        job.lastSampleMs = nowMs;
        job.active = active;
        job.returnedSinceSample.clear();
        double sec = dt / 1000.0;
        if (!active) {
            inactiveSec += sec;
            job.inactiveSec += sec;
            return;
        }
        List<String> ranked = out.stream().filter(id -> !job.reused(id) && !job.covered(id, out, pending)).toList();
        // A byproduct left out on its own (a chance output that never came) does not split the others' time.
        if (!ranked.stream().allMatch(job::byproduct)) {
            ranked = ranked.stream().filter(id -> !job.byproduct(id)).toList();
        }
        Map<String, ProfileJob.Verdict> blocked = new LinkedHashMap<>();
        for (Map.Entry<String, ProfileJob.Verdict> e : job.verdicts.entrySet()) {
            PushWhy why = e.getValue().why();
            if (job.reused(e.getKey()) || job.covered(e.getKey(), out, pending)) {
                continue;
            }
            boolean some = out.contains(e.getKey());
            // With some of it out, only a full machine is worth noting; otherwise it must still have crafts to send.
            if (some ? capacity(why) : pending.contains(e.getKey())) {
                blocked.put(e.getKey(), e.getValue());
            }
        }
        job.quietMs += dt;
        if (!job.stalled && job.quietMs > STALL_MS) {
            stall(job, dt);
        }
        for (String id : ranked) {
            long quiet = job.itemQuietMs.merge(id, dt, Long::sum);
            Item item = touch(job, id);
            item.longestGapSec = Math.max(item.longestGapSec, quiet / 1000.0);
        }
        job.itemQuietMs.keySet().retainAll(out);
        if (job.stalled) {
            job.stalledSec += sec;
            List<String> stuck = ranked.isEmpty() ? List.copyOf(blocked.keySet()) : ranked;
            for (String id : stuck) {
                touch(job, id).stalledSec += sec / stuck.size();
            }
            for (Map.Entry<String, ProfileJob.Verdict> e : blocked.entrySet()) {
                if (e.getValue().missing() != null) {
                    touch(job, e.getKey()).missing = e.getValue().missing();
                }
            }
            return;
        }
        for (String id : ranked) {
            Item item = touch(job, id);
            ProfileJob.Delta delta = job.sinceReturn.computeIfAbsent(id, k -> new ProfileJob.Delta());
            delta.share += sec / ranked.size();
            if (ranked.size() == 1) {
                item.soloSec += sec;
                delta.solo += sec;
                job.solo.merge(id, sec, Double::sum);
            } else {
                item.sharedSec += sec / ranked.size();
                delta.shared += sec / ranked.size();
            }
            busy(job, id, dt, nowMs);
        }
        for (Map.Entry<String, ProfileJob.Verdict> e : blocked.entrySet()) {
            Item item = touch(job, e.getKey());
            ProfileJob.Delta delta = job.sinceReturn.computeIfAbsent(e.getKey(), k -> new ProfileJob.Delta());
            PushWhy why = e.getValue().why();
            String reason = why == PushWhy.UNCHECKED ? "UNKNOWN" : why.name();
            item.blockedSec.merge(reason, sec, Double::sum);
            delta.blocked.merge(reason, sec, Double::sum);
            if (ranked.isEmpty()) {
                delta.share += sec / blocked.size();
            }
            if (e.getValue().missing() != null) {
                item.missing = e.getValue().missing();
            }
        }
    }

    /** The job has been quiet too long: what was charged since the last return is moved out of the ranking. */
    private void stall(ProfileJob job, long dt) {
        job.stalled = true;
        if (!date.equals(job.day)) {
            job.sinceReturn.clear(); // charged to an earlier day's file, which stays as written
        }
        for (Map.Entry<String, ProfileJob.Delta> e : job.sinceReturn.entrySet()) {
            Item item = touch(job, e.getKey());
            ProfileJob.Delta d = e.getValue();
            item.soloSec = Math.max(0, item.soloSec - d.solo);
            item.sharedSec = Math.max(0, item.sharedSec - d.shared);
            item.stalledSec += d.share;
            job.solo.merge(e.getKey(), -d.solo, Double::sum);
            d.blocked.forEach((why, s) -> item.blockedSec.computeIfPresent(why,
                    (k, v) -> v - s > 0.05 ? v - s : null));
        }
        job.sinceReturn.clear();
        job.stalledSec += (job.quietMs - dt) / 1000.0; // the current sample is added by the caller
    }

    private void busy(ProfileJob job, String id, long dt, long nowMs) {
        String where = job.machines.get(id);
        if (where == null) {
            return;
        }
        Machine machine = machines.computeIfAbsent(where, k -> new Machine());
        // Each wall second counts once, however many CPUs are waiting on the machine.
        long from = Math.max(nowMs - dt, machine.busyUntilMs);
        if (nowMs > from) {
            machine.busySec += (nowMs - from) / 1000.0;
            machine.busyUntilMs = nowMs;
        }
    }

    /** The job took back this much of an item. */
    public void returned(ProfileJob job, String id, long amount) {
        if (!job.reused(id)) {
            touch(job, id).made += amount;
            String where = job.machines.get(id);
            if (where != null) {
                machines.computeIfAbsent(where, k -> new Machine()).made.merge(id, amount, Long::sum);
            }
        }
        job.returnedSinceSample.add(id);
        job.quietMs = 0;
        job.stalled = false;
        job.sinceReturn.clear();
        job.itemQuietMs.remove(id);
    }

    /** The job ended. stillOut is what it is still waiting for; the time since the last sample is charged first. */
    public void finished(ProfileJob job, boolean success, Set<String> stillOut, long nowMs, String time) {
        Set<String> out = new HashSet<>(stillOut);
        out.addAll(job.returnedSinceSample);
        sample(job, out, Set.of(), job.active, nowMs);
        slowJobs.add(describe(job, success ? "done" : "cancelled", nowMs, time));
        slowJobs.sort(Comparator.comparingDouble((SlowJob j) -> j.sec).reversed());
        while (slowJobs.size() > SLOW_JOBS) {
            slowJobs.remove(slowJobs.size() - 1);
        }
    }

    public static SlowJob describe(ProfileJob job, String result, long nowMs, String time) {
        SlowJob out = new SlowJob();
        out.item = job.output;
        out.amount = job.amount;
        out.sec = (nowMs - job.startMs) / 1000.0;
        out.result = result;
        out.by = job.player ? "player" : "requester";
        out.stalledSec = job.stalledSec;
        out.inactiveSec = job.inactiveSec;
        job.solo.entrySet().stream().filter(e -> e.getValue() > 0).max(Map.Entry.comparingByValue()).ifPresent(e -> {
            out.waitedOn = e.getKey();
            out.waitedOnSec = e.getValue();
        });
        out.ended = time;
        return out;
    }

    /**
     * The file's text, under {@link #MAX_CHARS}. Items are listed worst first and the least significant ones, and
     * machines, are dropped until it fits; "dropped" says how many. This object keeps everything.
     */
    public String toJson(List<SlowJob> running) {
        CraftProfile file = new CraftProfile(date);
        file.profiler = profiler;
        file.inactiveSec = inactiveSec;
        file.slowJobs = slowJobs;
        file.runningJobs = running.stream().sorted(Comparator.comparingDouble((SlowJob j) -> j.sec).reversed())
                .limit(RUNNING_JOBS).toList();
        List<Map.Entry<String, Item>> sorted = new ArrayList<>(items.entrySet());
        sorted.sort(Comparator.<Map.Entry<String, Item>>comparingDouble(e -> e.getValue().soloSec)
                .thenComparingDouble(e -> score(e.getValue()))
                .thenComparingDouble(e -> e.getValue().stalledSec).reversed());
        // What to drop first is not the listing order: an item often blocked on a full machine matters too.
        List<Map.Entry<String, Item>> significant = new ArrayList<>(sorted);
        significant.sort(Comparator.<Map.Entry<String, Item>>comparingDouble(e -> score(e.getValue()))
                .thenComparingDouble(e -> e.getValue().stalledSec)
                .thenComparingLong(e -> e.getValue().made).reversed());
        List<Map.Entry<String, Machine>> busiest = new ArrayList<>(machines.entrySet());
        busiest.sort(Comparator.<Map.Entry<String, Machine>>comparingDouble(e -> e.getValue().busySec).reversed());
        // Stalled time is not in the score, so the worst stalled items are kept ahead of the rest.
        List<Map.Entry<String, Item>> stuck = sorted.stream().filter(e -> e.getValue().stalledSec > 0)
                .sorted(Comparator.<Map.Entry<String, Item>>comparingDouble(e -> e.getValue().stalledSec).reversed())
                .limit(STALLED_KEPT).toList();
        significant.removeAll(stuck);
        significant.addAll(0, stuck);

        // Each entry is measured once: the frame with the largest "dropped" counts, then entries while they fit.
        file.dropped.items = dropped.items + items.size();
        file.dropped.machines = dropped.machines + machines.size();
        int room = MAX_CHARS - 1 - GSON.toJson(file).length();
        Set<String> kept = new HashSet<>();
        int nextItem = 0;
        int nextMachine = 0;
        boolean moreItems = !significant.isEmpty();
        boolean moreMachines = !busiest.isEmpty();
        while (moreItems || moreMachines) {
            if (moreItems && (!moreMachines || nextItem <= nextMachine)) {
                Map.Entry<String, Item> e = significant.get(nextItem);
                int size = size(e.getKey(), e.getValue());
                if (size <= room) {
                    room -= size;
                    kept.add(e.getKey());
                    moreItems = ++nextItem < significant.size();
                } else {
                    moreItems = false;
                }
            } else {
                Map.Entry<String, Machine> e = busiest.get(nextMachine);
                Machine machine = trimmed(e.getValue());
                int size = size(e.getKey(), machine);
                if (size <= room) {
                    room -= size;
                    file.machines.put(e.getKey(), machine);
                    moreMachines = ++nextMachine < busiest.size();
                } else {
                    moreMachines = false;
                }
            }
        }
        sorted.stream().filter(e -> kept.contains(e.getKey())).forEach(e -> file.items.put(e.getKey(), e.getValue()));
        file.dropped.items = dropped.items + items.size() - file.items.size();
        file.dropped.machines = dropped.machines + machines.size() - file.machines.size();
        return GSON.toJson(file);
    }

    /** What one entry adds to the file: "key":value and a comma. */
    private static int size(String key, Object value) {
        return GSON.toJson(key).length() + GSON.toJson(value).length() + 2;
    }

    /** Reads a file written by {@link #toJson}, so the day's totals carry on after a restart. */
    public static CraftProfile fromJson(String json) {
        CraftProfile p = GSON.fromJson(json, CraftProfile.class);
        if (p == null || p.date == null || p.items == null || p.machines == null || p.slowJobs == null
                || p.profiler == null || p.dropped == null) {
            throw new IllegalArgumentException("not a craft profile");
        }
        p.legend = legend();
        p.runningJobs = new ArrayList<>();
        return p;
    }

    private static boolean capacity(PushWhy why) {
        return why == PushWhy.WONT_TAKE || why == PushWhy.BUSY || why == PushWhy.NOT_EMPTY || why == PushWhy.CLEARING;
    }

    /** Waiting for an ingredient is the ingredient's fault, so it does not make an item significant. */
    private static double score(Item item) {
        double score = item.soloSec + item.sharedSec;
        for (Map.Entry<String, Double> e : item.blockedSec.entrySet()) {
            if (!e.getKey().equals(PushWhy.MISSING_INPUT.name())) {
                score += e.getValue();
            }
        }
        return score;
    }

    private static Machine trimmed(Machine m) {
        Machine out = new Machine();
        out.busySec = m.busySec;
        m.made.entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(MADE_PER_MACHINE).forEach(e -> out.made.put(e.getKey(), e.getValue()));
        return out;
    }

    private static JsonSerializer<Double> rounded() {
        return (value, type, context) -> new JsonPrimitive(Math.round(value * 10) / 10.0);
    }

    private static Map<String, String> legend() {
        Map<String, String> l = new LinkedHashMap<>();
        l.put("about", "AE2 and Advanced AE autocrafting on this server for one day (server's local date). Sampled "
                + "about once a second per job; amounts are items, or mB for fluids and chemicals. Item times are "
                + "job-seconds, added across all jobs running at once, so they can exceed wall time (machines.busySec "
                + "does not). To find slow routes, start with the items with the most soloSec, then blockedSec.");
        l.put("soloSec", "Main ranking: the item was the only one a job had out in machines.");
        l.put("sharedSec", "1/N per second while N items were out. Catalysts and container items are in neither, nor "
                + "are byproducts while their product is out or waiting.");
        l.put("blockedSec", "By reason, crafts not sent. WONT_TAKE, BUSY, NOT_EMPTY, CLEARING = machine capacity (counted "
                + "even with some out). MISSING_INPUT = waiting on 'missing', look at that item instead. READY = CPU "
                + "limit (co-processors, power). LOCKED_*, NO_MACHINE, OFFLINE, NO_PROVIDER = setup. UNKNOWN = "
                + "provider type that cannot be inspected.");
        l.put("stalledSec", "Nothing came back to the job for over 10 min. Kept out of solo, shared and blocked.");
        l.put("inactiveSec", "CPU off or job suspended. Not charged to items.");
        l.put("jobs", "playerJobs/requesterJobs: jobs using the item. A job spanning a restart or midnight counts again.");
        l.put("longestGapSec", "Longest time the item was out in a job with none of it returning.");
        l.put("pattern", "Inputs of one of the item's patterns; 'machine' is where that pattern's ingredients go "
                + "(block id, dimension, x y z), 'providers' the most providers offering a pattern.");
        l.put("machines", "A pattern with several providers or faces is listed under one of them (always the same "
                + "one), standing for the group. busySec: seconds any job waited on it, each counted once (includes up "
                + "to 10 min of a later stall). made: what came back of items mapped to it.");
        l.put("jobLists", "slowJobs: longest finished or cancelled. runningJobs: longest still open at writing. sec "
                + "is since first seen; waitedOn had the most solo time.");
        l.put("profiler", "This profiler's cost on the server thread.");
        l.put("dropped", "Entries left out to keep the file small (least significant first). They are lost if the "
                + "server restarts.");
        return l;
    }
}
