package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The ingredient tree under one item of a job, joined with the live job rows. Pure data.
 * An item that appears several times is only expanded once, which also ends recipe loops.
 */
public final class CraftTree {
    public static final int MAX_NODES = 400;

    public enum Mark {
        /** Nothing to report. */
        NONE,
        /** This is where it stops: out in a machine with no return, or ready to push and not being pushed. */
        STUCK_HERE,
        /** Something further down this branch is stuck. */
        STUCK_BELOW
    }

    /**
     * One line of the tree, in display order.
     *
     * @param row      the job's row for this item, or null if the job no longer tracks it
     * @param repeated the item is expanded elsewhere in the tree, so its ingredients are not listed again
     * @param cut      some of its ingredients are not listed because the tree reached {@link #MAX_NODES}
     */
    public record Node<K>(K key, Row<K> row, int depth, boolean repeated, boolean cut, Mark mark) {
    }

    private static final class Builder<K> {
        final K key;
        final Row<K> row;
        final boolean repeated;
        final List<Builder<K>> children = new ArrayList<>();
        boolean cut;
        Mark mark = Mark.NONE;

        Builder(K key, Row<K> row, boolean repeated) {
            this.key = key;
            this.row = row;
            this.repeated = repeated;
        }
    }

    private CraftTree() {
    }

    public static <K> List<Node<K>> build(K root, List<Recipe<K>> recipes, List<Row<K>> rows, long nowMs) {
        Map<K, Row<K>> byKey = new HashMap<>();
        for (Row<K> r : rows) {
            byKey.merge(r.key, r, (a, b) -> a.finished ? b : a);
        }
        Map<K, List<Recipe<K>>> byOutput = RecipeWalk.byOutput(recipes);
        Builder<K> top = new Builder<>(root, byKey.get(root), false);
        Map<K, Builder<K>> expanded = new HashMap<>();
        expand(top, byOutput, byKey, expanded);
        mark(top, nowMs, new HashMap<>(), expanded, new HashSet<>());
        List<Node<K>> out = new ArrayList<>();
        flatten(top, 0, out);
        return out;
    }

    /** True if the tree hit {@link #MAX_NODES} and some ingredients are not listed. */
    public static <K> boolean cut(List<Node<K>> nodes) {
        for (Node<K> n : nodes) {
            if (n.cut()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Breadth first, so that when the size limit is hit it is the deepest levels that are left out, never the
     * direct ingredients of an item that is listed. Each item is expanded once, where it is nearest the top.
     */
    private static <K> void expand(Builder<K> top, Map<K, List<Recipe<K>>> byOutput, Map<K, Row<K>> rows,
                                   Map<K, Builder<K>> expanded) {
        ArrayDeque<Builder<K>> queue = new ArrayDeque<>();
        expanded.put(top.key, top);
        queue.add(top);
        int count = 1;
        while (!queue.isEmpty()) {
            Builder<K> node = queue.poll();
            for (K key : ingredients(node.key, byOutput, rows)) {
                if (count >= MAX_NODES) {
                    node.cut = true;
                    break;
                }
                count++;
                boolean repeated = expanded.containsKey(key) && byOutput.containsKey(key);
                Builder<K> child = new Builder<>(key, rows.get(key), repeated);
                node.children.add(child);
                if (!repeated && byOutput.containsKey(key)) {
                    expanded.put(key, child);
                    queue.add(child);
                }
            }
        }
    }

    private static <K> Set<K> ingredients(K key, Map<K, List<Recipe<K>>> byOutput, Map<K, Row<K>> rows) {
        Set<K> ingredients = new LinkedHashSet<>();
        for (Recipe<K> recipe : byOutput.getOrDefault(key, List.of())) {
            for (List<K> slot : recipe.inputs()) {
                if (slot.isEmpty()) {
                    continue;
                }
                boolean any = false;
                for (K alternative : slot) {
                    if (rows.containsKey(alternative)) {
                        ingredients.add(alternative);
                        any = true;
                    }
                }
                if (!any) {
                    ingredients.add(slot.get(0));
                }
            }
        }
        return ingredients;
    }

    /**
     * The lines to show under the screen's filters: those that pass, plus the ones above them so each keeps its
     * place in the tree. A line passes if it matches the search and, when finished items are hidden, is still
     * waiting (Crafting or Scheduled) or marked as leading to something stuck. The verdict is read from the full tree.
     */
    public static <K> List<Node<K>> filter(List<Node<K>> nodes, boolean hideFinished, Predicate<K> matches) {
        List<Node<K>> out = new ArrayList<>();
        BitSet shownAt = new BitSet(); // depths that have a shown line still looking for its parent
        for (int i = nodes.size() - 1; i >= 0; i--) { // bottom up: ingredients before what they make
            Node<K> n = nodes.get(i);
            boolean live = waiting(n.row()) || n.mark() != Mark.NONE;
            boolean show = shownAt.get(n.depth() + 1) || (live || !hideFinished) && matches.test(n.key());
            shownAt.clear(n.depth() + 1);
            if (show) {
                shownAt.set(n.depth());
                out.add(n);
            }
        }
        Collections.reverse(out);
        return out;
    }

    private static <K> boolean waiting(Row<K> r) {
        return r != null && !r.finished && (r.active > 0 || r.pending > 0);
    }

    /** What a subtree holds (something still waiting, something stuck) and how its top line is marked. */
    private record Below(boolean waiting, boolean stuck, Mark mark) {
    }

    private static <K> Below mark(Builder<K> node, long nowMs, Map<K, Below> done, Map<K, Builder<K>> expanded,
                                 Set<K> walking) {
        if (node.repeated) {
            // Its ingredients are listed elsewhere: repeat that verdict, judging it now if it comes later.
            Below earlier = done.get(node.key);
            Builder<K> twin = expanded.get(node.key);
            if (earlier == null && twin != null && !walking.contains(node.key)) {
                earlier = mark(twin, nowMs, done, expanded, walking);
            }
            if (earlier != null) {
                node.mark = earlier.mark();
                return earlier;
            }
            // A loop back to an item that is still being walked. Whether it is merely waiting is decided there.
            boolean out = waiting(node.row) && Stall.classify(node.row, nowMs) == Stall.Status.OUT_IN_MACHINE;
            node.mark = out ? Mark.STUCK_HERE : Mark.NONE;
            return new Below(waiting(node.row), out, node.mark);
        }
        Below known = done.get(node.key);
        if (known != null && expanded.get(node.key) == node) {
            return known; // already judged, out of display order, for a repeat of it
        }
        walking.add(node.key);
        // Ingredients left out by the size limit may be what it waits for: never blame it for waiting.
        boolean waitingBelow = node.cut;
        boolean stuckBelow = false;
        for (Builder<K> child : node.children) {
            Below b = mark(child, nowMs, done, expanded, walking);
            waitingBelow |= b.waiting();
            stuckBelow |= b.stuck();
        }
        walking.remove(node.key);
        boolean stuckHere = false;
        if (waiting(node.row)) {
            Stall.Status status = Stall.classify(node.row, nowMs);
            stuckHere = status == Stall.Status.OUT_IN_MACHINE
                    || status == Stall.Status.WAITING_TO_PUSH && !waitingBelow;
        }
        node.mark = stuckHere ? Mark.STUCK_HERE : stuckBelow ? Mark.STUCK_BELOW : Mark.NONE;
        Below result = new Below(waitingBelow || waiting(node.row), stuckHere || stuckBelow, node.mark);
        done.put(node.key, result);
        return result;
    }

    private static <K> void flatten(Builder<K> node, int depth, List<Node<K>> out) {
        out.add(new Node<>(node.key, node.row, depth, node.repeated, node.cut, node.mark));
        for (Builder<K> child : node.children) {
            flatten(child, depth + 1, out);
        }
    }

    /**
     * True if a line is still waiting on something but has not been watched long enough to tell moving from
     * stuck. "Nothing is stuck" can't be said yet.
     */
    public static <K> boolean undecided(List<Node<K>> nodes, long nowMs) {
        for (Node<K> n : nodes) {
            if (waiting(n.row()) && Stall.classify(n.row(), nowMs) == Stall.Status.WATCHING) {
                return true;
            }
        }
        return false;
    }

    /** The items where the branch actually stops, each once. */
    public static <K> List<K> culprits(List<Node<K>> nodes) {
        List<K> out = new ArrayList<>();
        for (Node<K> n : nodes) {
            if (n.mark() == Mark.STUCK_HERE && !out.contains(n.key())) {
                out.add(n.key());
            }
        }
        return out;
    }
}
