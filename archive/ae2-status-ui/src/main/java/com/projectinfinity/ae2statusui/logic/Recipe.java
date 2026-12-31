package com.projectinfinity.ae2statusui.logic;

import java.util.List;

/**
 * One crafting pattern of a job, reduced to what the tree needs.
 *
 * @param outputs everything the pattern produces
 * @param inputs  one list per input slot: the keys that slot accepts
 */
public record Recipe<K>(List<K> outputs, List<List<K>> inputs) {
}
