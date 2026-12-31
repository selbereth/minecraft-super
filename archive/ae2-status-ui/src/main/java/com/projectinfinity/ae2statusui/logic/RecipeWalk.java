package com.projectinfinity.ae2statusui.logic;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Picks the recipes of a job that lie under one item, nearest first, so a size limit cuts the deepest ones. */
public final class RecipeWalk {
    private RecipeWalk() {
    }

    /**
     * Recipes by what they make. Only the first (primary) output counts, as in AE2: the others are byproducts,
     * such as the empty bucket handed back by a recipe that uses a water bucket, not things the recipe makes.
     */
    public static <K> Map<K, List<Recipe<K>>> byOutput(Iterable<Recipe<K>> recipes) {
        Map<K, List<Recipe<K>>> map = new HashMap<>();
        for (Recipe<K> r : recipes) {
            if (!r.outputs().isEmpty()) {
                map.computeIfAbsent(r.outputs().get(0), k -> new ArrayList<>()).add(r);
            }
        }
        return map;
    }

    public static <K> List<Recipe<K>> under(K root, Iterable<Recipe<K>> recipes) {
        Map<K, List<Recipe<K>>> map = byOutput(recipes);
        Set<Recipe<K>> found = new LinkedHashSet<>();
        Set<K> seen = new HashSet<>();
        ArrayDeque<K> queue = new ArrayDeque<>();
        queue.add(root);
        seen.add(root);
        while (!queue.isEmpty()) {
            for (Recipe<K> r : map.getOrDefault(queue.poll(), List.of())) {
                if (found.add(r)) {
                    for (List<K> slot : r.inputs()) {
                        for (K in : slot) {
                            if (seen.add(in)) {
                                queue.add(in);
                            }
                        }
                    }
                }
            }
        }
        return new ArrayList<>(found);
    }
}
