package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.jetbrains.annotations.Nullable;

/**
 * The flat list of requests of one server reply: A to Z, searched and filtered.
 *
 * @param <K> the item key; two rows with equal keys are duplicates
 */
public final class RequesterView<K> {
    public enum Filter {
        ALL, PROBLEMS, CRAFTING, OFF
    }

    /** One slot of one requester; {@code pos} is the packed block position. Stays the same between replies. */
    public record Id(String dim, long pos, int slot) {
    }

    public record Entry<K>(Id id, K key, String name, String modId, RequesterStatus status, boolean problem,
                           boolean on) {
        private boolean in(Filter filter) {
            return switch (filter) {
                case ALL -> true;
                case PROBLEMS -> problem;
                case CRAFTING -> status == RequesterStatus.CRAFTING || status == RequesterStatus.EXPORTING;
                case OFF -> !on;
            };
        }
    }

    private final List<Entry<K>> all;
    private final Map<K, Integer> keys = new HashMap<>();

    public RequesterView(List<Entry<K>> entries) {
        List<Entry<K>> sorted = new ArrayList<>(entries);
        Comparator<Entry<K>> byName = Comparator.comparing(Entry::name, String.CASE_INSENSITIVE_ORDER);
        sorted.sort(byName.thenComparing((Entry<K> e) -> e.id().dim())
                .thenComparingLong(e -> e.id().pos())
                .thenComparingInt(e -> e.id().slot()));
        all = List.copyOf(sorted);
        for (Entry<K> e : all) {
            keys.merge(e.key(), 1, Integer::sum);
        }
    }

    public List<Entry<K>> all() {
        return all;
    }

    /**
     * @param search  part of the name, or "@" and part of the mod id
     * @param onlyKey show only the rows of this key (the duplicate badge), or null for all
     */
    public List<Entry<K>> shown(Filter filter, String search, @Nullable K onlyKey) {
        String text = search.trim().toLowerCase(Locale.ROOT);
        boolean mod = text.startsWith("@");
        String part = mod ? text.substring(1) : text;
        List<Entry<K>> out = new ArrayList<>();
        for (Entry<K> e : all) {
            if (e.in(filter) && (onlyKey == null || onlyKey.equals(e.key()))
                    && (mod ? e.modId() : e.name()).toLowerCase(Locale.ROOT).contains(part)) {
                out.add(e);
            }
        }
        return out;
    }

    /** The rows with these ids that still exist, whatever their status now, in list order. */
    public List<Entry<K>> still(Set<Id> ids) {
        return all.stream().filter(e -> ids.contains(e.id())).toList();
    }

    /** The number on a chip: all rows of the filter, whatever the search says. */
    public int count(Filter filter) {
        int n = 0;
        for (Entry<K> e : all) {
            if (e.in(filter)) {
                n++;
            }
        }
        return n;
    }

    /** How many rows hold this key. */
    public int sameKey(K key) {
        return keys.getOrDefault(key, 0);
    }

    /** Cuts the selection to the shown rows, so a bulk action never touches a hidden one. */
    public static <K> void retainShown(Set<Id> selected, List<Entry<K>> shown) {
        selected.retainAll(shown.stream().map(Entry::id).collect(Collectors.toSet()));
    }
}
