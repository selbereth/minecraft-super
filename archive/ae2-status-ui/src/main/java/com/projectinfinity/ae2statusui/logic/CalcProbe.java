package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * What one AE2 crafting calculation is spending its time on, for the Calculating screen: which attempt it is on
 * (full amount, smaller amounts, or listing what is missing), how many planning steps it has taken, and the items
 * it has planned most often, with how many patterns make each.
 * <p>
 * Every method except {@link #view} is called on the calculation's own thread only. That thread publishes a
 * {@link View} now and then; {@link #view} may be read from any thread. The clock is passed in so it can be tested.
 */
public final class CalcProbe<K> {
    /** Items kept in a {@link View}, the most asked-for or most crafted first. */
    public static final int TOP = 5;
    /** The clock is checked every this many steps. */
    static final int CHECK_EVERY = 4096;
    /** A new view is published at most this often. */
    static final long PUBLISH_NANOS = 250_000_000L;

    /** One item: how often it was asked for, how many crafts of it were tried, and its pattern count. */
    public record Hot<K>(K key, long requests, long crafts, int patterns) {
    }

    /**
     * {@code attempt} counts craft attempts (1 = the full amount); {@code listingMissing} is true once every attempt
     * failed and AE2 runs again to list the missing items. {@code patterns} is -1 if the item was never crafted.
     */
    public record View<K>(int attempt, long attemptAmount, boolean listingMissing, long steps, List<Hot<K>> hot) {
    }

    private static final class Count {
        long requests;
        long crafts;
        int patterns = -1;
    }

    private final LongSupplier clock;
    private final Map<K, Count> counts = new HashMap<>();
    private long steps;
    private int attempt;
    private long attemptAmount;
    private boolean listingMissing;
    private long lastPublish;
    private volatile View<K> view;

    /** {@code clock} gives nanoseconds, like System::nanoTime. */
    public CalcProbe(LongSupplier clock) {
        this.clock = clock;
    }

    /** AE2 starts a craft attempt for {@code amount}; {@code simulate} = the last run that lists what's missing. */
    public void attempt(boolean simulate, long amount) {
        attempt++;
        attemptAmount = amount;
        listingMissing = simulate;
        publish();
    }

    /** AE2 asks for {@code key} (a node of the crafting tree is requested). */
    public void request(K key) {
        counts.computeIfAbsent(key, k -> new Count()).requests++;
        if (++steps % CHECK_EVERY == 0 && clock.getAsLong() - lastPublish >= PUBLISH_NANOS) {
            publish();
        }
    }

    /** AE2 tries crafting {@code times} of {@code key} with one of its patterns (the try may fail). */
    public void craft(K key, long times) {
        counts.computeIfAbsent(key, k -> new Count()).crafts += times;
    }

    /** AE2 found {@code patterns} usable patterns for {@code key} (the most seen is kept). */
    public void patterns(K key, int patterns) {
        Count c = counts.computeIfAbsent(key, k -> new Count());
        c.patterns = Math.max(c.patterns, patterns);
    }

    /** Builds and publishes a view of the counts so far. */
    public void publish() {
        lastPublish = clock.getAsLong();
        List<Map.Entry<K, Count>> all = new ArrayList<>(counts.entrySet());
        // An item with several patterns is asked for once but crafted many times: rank by whichever is larger.
        all.sort(Comparator.comparingLong((Map.Entry<K, Count> e) -> Math.max(e.getValue().requests,
                e.getValue().crafts)).reversed());
        List<Hot<K>> hot = new ArrayList<>();
        for (int i = 0; i < Math.min(TOP, all.size()); i++) {
            Count c = all.get(i).getValue();
            hot.add(new Hot<>(all.get(i).getKey(), c.requests, c.crafts, c.patterns));
        }
        view = new View<>(attempt, attemptAmount, listingMissing, steps, List.copyOf(hot));
    }

    /** The last published view, or null before the first. */
    public View<K> view() {
        return view;
    }
}
