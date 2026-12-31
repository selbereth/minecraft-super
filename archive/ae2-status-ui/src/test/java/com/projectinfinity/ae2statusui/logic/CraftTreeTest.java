package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class CraftTreeTest {
    private static final long LONG_AGO = 0;
    private static final long NOW = 10 * Stall.HISTORY_MS;

    private static Row<String> row(String key, long active, long pending, long changedMs) {
        Row<String> r = new Row<>(1, key, changedMs);
        r.active = active;
        r.pending = pending;
        return r;
    }

    private static Recipe<String> recipe(String out, String... in) {
        return new Recipe<>(List.of(out), Arrays.stream(in).map(List::of).toList());
    }

    private static CraftTree.Node<String> find(List<CraftTree.Node<String>> nodes, String key) {
        return nodes.stream().filter(n -> n.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void blamesTheDeepestItemNotTheOnesWaitingOnIt() {
        var nodes = CraftTree.build("machine", List.of(recipe("machine", "gear"), recipe("gear", "ingot")),
                List.of(row("machine", 0, 1, LONG_AGO), row("gear", 0, 4, LONG_AGO), row("ingot", 16, 0, LONG_AGO)), NOW);
        assertEquals(List.of("ingot"), CraftTree.culprits(nodes));
        assertEquals(CraftTree.Mark.STUCK_BELOW, find(nodes, "machine").mark());
        assertEquals(2, find(nodes, "ingot").depth());
    }

    @Test
    void readyButNotPushedIsTheCulprit() {
        var nodes = CraftTree.build("gear", List.of(recipe("gear", "ingot")), List.of(row("gear", 0, 4, LONG_AGO)), NOW);
        assertEquals(List.of("gear"), CraftTree.culprits(nodes));
        assertNull(find(nodes, "ingot").row());
    }

    @Test
    void movingIngredientsAreNotStuck() {
        var nodes = CraftTree.build("gear", List.of(recipe("gear", "ingot")),
                List.of(row("gear", 0, 4, LONG_AGO), row("ingot", 3, 0, NOW - 1000)), NOW);
        assertTrue(CraftTree.culprits(nodes).isEmpty());
    }

    @Test
    void loopsEnd() {
        var nodes = CraftTree.build("a", List.of(recipe("a", "b"), recipe("b", "a")),
                List.of(row("a", 0, 1, LONG_AGO), row("b", 1, 0, LONG_AGO)), NOW);
        assertEquals(3, nodes.size());
        assertTrue(nodes.get(2).repeated());
        assertEquals(List.of("b"), CraftTree.culprits(nodes));
    }

    @Test
    void sharedIngredientKeepsBothBranchesMarked() {
        var nodes = CraftTree.build("top", List.of(recipe("top", "l", "r"), recipe("l", "x"), recipe("r", "x"),
                recipe("x", "ore")), List.of(row("x", 0, 1, LONG_AGO), row("ore", 5, 0, LONG_AGO)), NOW);
        assertEquals(CraftTree.Mark.STUCK_BELOW, find(nodes, "l").mark());
        assertEquals(CraftTree.Mark.STUCK_BELOW, find(nodes, "r").mark());
        assertEquals(List.of("ore"), CraftTree.culprits(nodes));
    }

    @Test
    void picksTheSubstituteTheJobUses() {
        var any = new Recipe<>(List.of("chest"), List.of(List.of("oak", "birch")));
        var nodes = CraftTree.build("chest", List.of(any), List.of(row("birch", 1, 0, LONG_AGO)), NOW);
        assertEquals("birch", nodes.get(1).key());
    }

    @Test
    void byproductsAreNotMadeByThePatternThatReturnsThem() {
        // concrete <- powder + water bucket, which hands the empty bucket back; water bucket <- bucket
        var concrete = new Recipe<>(List.of("concrete", "bucket"), List.of(List.of("powder"), List.of("water")));
        var nodes = CraftTree.build("concrete", List.of(concrete, recipe("water", "bucket")),
                List.of(row("water", 0, 1, LONG_AGO), row("bucket", 0, 0, LONG_AGO)), NOW);
        assertEquals(List.of("concrete", "powder", "water", "bucket"), nodes.stream().map(CraftTree.Node::key).toList());
        assertEquals(List.of("water"), CraftTree.culprits(nodes));
        assertEquals(List.of(), RecipeWalk.under("bucket", List.of(concrete)));
    }

    @Test
    void aHugeBranchDoesNotHideItsSiblingsOrBlameTheTop() {
        var recipes = new java.util.ArrayList<Recipe<String>>();
        recipes.add(recipe("root", "a", "z"));
        recipes.add(recipe("a", java.util.stream.IntStream.range(0, 450).mapToObj(i -> "leaf" + i).toArray(String[]::new)));
        recipes.add(recipe("z", "ore"));
        var nodes = CraftTree.build("root", recipes,
                List.of(row("root", 0, 1, LONG_AGO), row("a", 0, 1, LONG_AGO), row("z", 5, 0, LONG_AGO)), NOW);
        assertEquals(CraftTree.MAX_NODES, nodes.size());
        assertEquals(List.of("z"), CraftTree.culprits(nodes));
        assertTrue(CraftTree.cut(nodes));
        assertTrue(find(nodes, "a").cut());
    }

    @Test
    void aRepeatSeenBeforeItsExpandedCopyGetsTheSameVerdict() {
        // top <- a, x; a <- x; x <- ore. Breadth first, x is expanded directly under top, and the copy under a
        // comes first in display order.
        var nodes = CraftTree.build("top", List.of(recipe("top", "a", "x"), recipe("a", "x"), recipe("x", "ore")),
                List.of(row("a", 0, 1, LONG_AGO), row("x", 0, 1, LONG_AGO), row("ore", 5, 0, LONG_AGO)), NOW);
        var xs = nodes.stream().filter(n -> n.key().equals("x")).toList();
        assertEquals(2, xs.size());
        assertTrue(xs.get(0).repeated());
        assertEquals(CraftTree.Mark.STUCK_BELOW, xs.get(0).mark());
        assertEquals(CraftTree.Mark.STUCK_BELOW, find(nodes, "a").mark());
        assertEquals(List.of("ore"), CraftTree.culprits(nodes));
    }

    @Test
    void aRowStillBeingWatchedLeavesTheVerdictOpen() {
        // Just opened: the Stick row is not moving, but it has not been watched long enough to call it stuck.
        Row<String> stick = row("stick", 0, 100, NOW - 12_000);
        stick.known = false;
        var nodes = CraftTree.build("stick", List.of(recipe("stick", "planks")), List.of(stick), NOW);
        assertTrue(CraftTree.culprits(nodes).isEmpty());
        assertTrue(CraftTree.undecided(nodes, NOW));
        // A minute later it is called out.
        var later = CraftTree.build("stick", List.of(recipe("stick", "planks")), List.of(stick), NOW + 60_000);
        assertEquals(List.of("stick"), CraftTree.culprits(later));
        assertFalse(CraftTree.undecided(later, NOW + 60_000));
    }

    private static List<String> keys(List<CraftTree.Node<String>> nodes) {
        return nodes.stream().map(CraftTree.Node::key).toList();
    }

    @Test
    void searchKeepsTheLinesAboveAMatch() {
        var nodes = CraftTree.build("top", List.of(recipe("top", "l", "r"), recipe("l", "ore"), recipe("r", "sand")),
                List.of(), NOW);
        assertEquals(List.of("top", "r", "sand"), keys(CraftTree.filter(nodes, false, "sand"::equals)));
        assertEquals(List.of("top", "l"), keys(CraftTree.filter(nodes, false, "l"::equals)));
        assertEquals(List.of(), keys(CraftTree.filter(nodes, false, "glass"::equals)));
        assertEquals(keys(nodes), keys(CraftTree.filter(nodes, false, k -> true)));
    }

    @Test
    void hidingFinishedKeepsThePathToWhatIsStillLive() {
        Row<String> done = row("done", 0, 0, LONG_AGO);
        done.finished = true;
        var nodes = CraftTree.build("top", List.of(recipe("top", "mid", "done"), recipe("mid", "ore")),
                List.of(done, row("ore", 5, 0, LONG_AGO)), NOW);
        // top and mid are not tracked by the job but lead to the ore; the finished item goes.
        assertEquals(List.of("top", "mid", "ore"), keys(CraftTree.filter(nodes, true, k -> true)));
        assertEquals(List.of(), keys(CraftTree.filter(nodes, true, "done"::equals)));
    }

    @Test
    void hidingFinishedAlsoHidesAnItemThatIsOnlyStored() {
        var held = row("held", 0, 0, LONG_AGO);
        held.stored = 64;
        var nodes = CraftTree.build("top", List.of(recipe("top", "held", "ore")),
                List.of(held, row("ore", 5, 0, LONG_AGO)), NOW);
        assertEquals(List.of("top", "ore"), keys(CraftTree.filter(nodes, true, k -> true)));
        assertEquals(List.of("top", "held", "ore"), keys(CraftTree.filter(nodes, false, k -> true)));
    }

    @Test
    void hidingFinishedKeepsARepeatThatLeadsToSomethingStuck() {
        var nodes = CraftTree.build("top", List.of(recipe("top", "x", "a"), recipe("a", "x"), recipe("x", "ore")),
                List.of(row("ore", 5, 0, LONG_AGO)), NOW);
        assertEquals(List.of("top", "x", "ore", "a", "x"), keys(CraftTree.filter(nodes, true, k -> true)));
    }

    @Test
    void walkReturnsOnlyRecipesUnderTheItemNearestFirst() {
        var far = recipe("ingot", "ore");
        var near = recipe("gear", "ingot");
        var other = recipe("glass", "sand");
        assertEquals(List.of(near, far), RecipeWalk.under("gear", List.of(far, other, near)));
    }
}
