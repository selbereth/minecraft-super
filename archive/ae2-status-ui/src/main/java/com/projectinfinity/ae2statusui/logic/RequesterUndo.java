package com.projectinfinity.ae2statusui.logic;

import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/** Turns the edits the server accepted into the edits that take them back. */
public final class RequesterUndo {
    /**
     * One edit as the client knows it, with enough of the row before it to take it back.
     *
     * @param dim      the requester's dimension, or null (with slot -1) for an ADD to the first free slot
     * @param oldValue SET_*: the value it replaces (0 or 1 for on/off); newValue the value set
     * @param key      REMOVE and ADD: the request's item, keep, batch and on/off
     */
    public record Change<K>(Op op, @Nullable String dim, long pos, int slot, int keyHash, long oldValue,
                            long newValue, @Nullable K key, long keep, long batch, boolean on) {
        public static <K> Change<K> set(Op op, String dim, long pos, int slot, int keyHash, long oldValue,
                                        long newValue) {
            return new Change<>(op, dim, pos, slot, keyHash, oldValue, newValue, null, 0, 0, false);
        }

        public static <K> Change<K> remove(String dim, long pos, int slot, int keyHash, K key, long keep, long batch,
                                           boolean on) {
            return new Change<>(Op.REMOVE, dim, pos, slot, keyHash, 0, 0, key, keep, batch, on);
        }

        public static <K> Change<K> add(@Nullable String dim, long pos, int slot, int keyHash, K key, long keep,
                                        long batch, boolean on) {
            return new Change<>(Op.ADD, dim, pos, slot, keyHash, 0, 0, key, keep, batch, on);
        }

        public static <K> Change<K> addFirstFree(int keyHash, K key, long keep, long batch, boolean on) {
            return add(null, 0, -1, keyHash, key, keep, batch, on);
        }

        /** The same change at the slot the server's reply names, with the key's hash as the server has it. */
        public Change<K> at(@Nullable String dim, long pos, int slot, int keyHash) {
            return new Change<>(op, dim, pos, slot, keyHash, oldValue, newValue, key, keep, batch, on);
        }

        /**
         * Whether an undo can send this. Not an ADD of an item the client can't name as the server does, nor a keep or
         * batch outside the server's bounds: ME Requester's own screen allows larger ones.
         */
        public boolean acceptable() {
            return switch (op) {
                case SET_KEEP -> RequesterRules.validKeep(newValue);
                case SET_BATCH -> RequesterRules.validBatch(newValue);
                case ADD -> key != null && RequesterRules.validKeep(keep) && RequesterRules.validBatch(batch);
                case SET_ON, REMOVE -> true;
            };
        }

        private Change<K> inverted() {
            return switch (op) {
                case SET_ON, SET_KEEP, SET_BATCH -> set(op, dim, pos, slot, keyHash, newValue, oldValue);
                case REMOVE -> add(dim, pos, slot, keyHash, key, keep, batch, on);
                case ADD -> remove(dim, pos, slot, keyHash, key, keep, batch, on);
            };
        }
    }

    private RequesterUndo() {
    }

    /**
     * The edits that undo the changes answered OK, last first. {@code codes} are in the order of {@code changes}; an
     * ADD must already be moved to the slot from the reply ({@link Change#at}).
     */
    public static <K> List<Change<K>> inverse(List<Change<K>> changes, List<Code> codes) {
        List<Change<K>> out = new ArrayList<>();
        for (int i = Math.min(changes.size(), codes.size()) - 1; i >= 0; i--) {
            if (codes.get(i) == Code.OK) {
                out.add(changes.get(i).inverted());
            }
        }
        return out;
    }

    /** The entries of an undo that were not answered OK, in the same order, to try again. */
    public static <K> List<Change<K>> notDone(List<Change<K>> changes, List<Code> codes) {
        List<Change<K>> out = new ArrayList<>();
        for (int i = 0; i < changes.size(); i++) {
            if (i >= codes.size() || codes.get(i) != Code.OK) {
                out.add(changes.get(i));
            }
        }
        return out;
    }
}
