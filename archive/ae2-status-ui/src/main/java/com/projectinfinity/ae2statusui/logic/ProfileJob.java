package com.projectinfinity.ae2statusui.logic;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What {@link CraftProfile} remembers about one running crafting job. Held in memory only. */
public final class ProfileJob {
    /** Longest pattern input list kept. */
    public static final int MAX_INPUTS = 9;

    public final String output;
    public final long amount;
    /** Started by a player (no requester waits for the result). */
    public final boolean player;
    public final long startMs;
    public long lastSampleMs;
    /** Whether the CPU was running at the last sample. */
    boolean active = true;
    /** Items that came back since the last sample: they were out for part of it. */
    final Set<String> returnedSinceSample = new HashSet<>();

    /** Day the fields below refer to; a new day counts the job again. */
    String day;
    final Set<String> counted = new HashSet<>();
    /** Active time since anything last came back to the job. */
    long quietMs;
    boolean stalled;
    /** What was added to the day's totals since the last return, to move to "stalled" if it turns out to be one. */
    final Map<String, Delta> sinceReturn = new HashMap<>();
    /** How long each item out in machines has gone without a return of that item. */
    final Map<String, Long> itemQuietMs = new HashMap<>();
    /** Seconds each item kept this job waiting (solo time), for the slow job list. */
    final Map<String, Double> solo = new HashMap<>();
    double stalledSec;
    double inactiveSec;

    private final Map<String, List<String>> inputs = new HashMap<>();
    private final Map<String, Integer> providers = new HashMap<>();
    private final Set<String> reused = new HashSet<>();
    private final Set<String> produced = new HashSet<>();
    final Map<String, String> machines = new HashMap<>();
    private final Set<String> primaries = new HashSet<>();
    /** For each further output of a pattern, the products it comes with. */
    private final Map<String, Set<String>> comesWith = new HashMap<>();
    final Map<String, Verdict> verdicts = new HashMap<>();

    /** Why an item's crafts are not being sent, from the last diagnosis. */
    record Verdict(PushWhy why, String missing) {
    }

    static final class Delta {
        double solo;
        double shared;
        /** This item's share of the time, used if it has to be counted as stalled instead. */
        double share;
        final Map<String, Double> blocked = new HashMap<>();
    }

    public ProfileJob(String output, long amount, boolean player, long nowMs) {
        this.output = output;
        this.amount = amount;
        this.player = player;
        this.startMs = nowMs;
        this.lastSampleMs = nowMs;
    }

    /**
     * Notes one pattern of the job: what it takes, gives and hands back (container items). Anything handed back, or
     * given no more than it takes (a catalyst), is left out of the "out in machines" ranking unless some other
     * pattern really makes it. The first output that is really made is the product (out is in the pattern's order);
     * the others are byproducts of it. machine is where the pattern's ingredients go, and may be null.
     */
    public void pattern(Map<String, Long> in, Map<String, Long> out, Set<String> containers, int providerCount,
                        String machine) {
        String primary = null;
        List<String> list = in.entrySet().stream().limit(MAX_INPUTS).map(e -> e.getValue() + "x " + e.getKey()).toList();
        reused.addAll(containers);
        for (Map.Entry<String, Long> e : out.entrySet()) {
            String item = e.getKey();
            inputs.putIfAbsent(item, list);
            providers.merge(item, providerCount, Math::max);
            if (machine != null) {
                machines.putIfAbsent(item, machine);
            }
            if (e.getValue() <= in.getOrDefault(item, 0L)) {
                reused.add(item);
            } else if (!containers.contains(item)) {
                produced.add(item);
                if (primary == null) {
                    primary = item;
                    primaries.add(item);
                } else {
                    comesWith.computeIfAbsent(item, k -> new HashSet<>()).add(primary);
                }
            }
        }
    }

    /** True for a reusable catalyst or container item. */
    public boolean reused(String item) {
        return reused.contains(item) && !produced.contains(item);
    }

    /** True for an item that no pattern of the job makes as its product. */
    boolean byproduct(String item) {
        return comesWith.containsKey(item) && !primaries.contains(item);
    }

    /** True for a byproduct whose product is out or still to be sent: the time is the product's. */
    boolean covered(String item, Set<String> out, Set<String> pending) {
        return byproduct(item) && comesWith.get(item).stream().anyMatch(p -> out.contains(p) || pending.contains(p));
    }

    /** What the last diagnosis said about one item. missing may be null. */
    public void verdict(String item, PushWhy why, String missing) {
        verdicts.put(item, new Verdict(why, why == PushWhy.MISSING_INPUT ? missing : null));
    }

    /** A new diagnosis replaces the old one as a whole. */
    public void clearVerdicts() {
        verdicts.clear();
    }

    List<String> inputsOf(String item) {
        return inputs.get(item);
    }

    int providersOf(String item) {
        return providers.getOrDefault(item, 0);
    }
}
