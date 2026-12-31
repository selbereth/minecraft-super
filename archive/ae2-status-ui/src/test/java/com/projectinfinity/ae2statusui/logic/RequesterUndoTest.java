package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import com.projectinfinity.ae2statusui.logic.RequesterUndo.Change;
import java.util.List;
import org.junit.jupiter.api.Test;

class RequesterUndoTest {
    @Test
    void invertsSetRemoveAndAdd() {
        List<Change<String>> done = List.of(
                Change.set(Op.SET_KEEP, "d", 1, 2, 7, 10, 20),
                Change.remove("d", 1, 3, 8, "iron", 64, 16, false),
                Change.addFirstFree(9, "gold", 5, 1, true).at("d", 4, 0, 9));
        assertEquals(List.of(
                        Change.remove("d", 4, 0, 9, "gold", 5, 1, true),
                        Change.add("d", 1, 3, 8, "iron", 64, 16, false),
                        Change.<String>set(Op.SET_KEEP, "d", 1, 2, 7, 20, 10)),
                RequesterUndo.inverse(done, List.of(Code.OK, Code.OK, Code.OK)));
    }

    @Test
    void onlyAcceptedChangesAreUndone() {
        List<Change<String>> sent = List.of(
                Change.set(Op.SET_ON, "d", 1, 0, 7, 1, 0),
                Change.set(Op.SET_ON, "d", 1, 1, 7, 1, 0),
                Change.set(Op.SET_ON, "d", 1, 2, 7, 1, 0));
        assertEquals(List.of(Change.<String>set(Op.SET_ON, "d", 1, 1, 7, 0, 1)),
                RequesterUndo.inverse(sent, List.of(Code.CHANGED, Code.OK, Code.LOCKED)));
    }

    @Test
    void failedPartOfAnUndoStaysInOrder() {
        List<Change<String>> undo = List.of(
                Change.add("d", 1, 0, 7, "iron", 64, 16, true),
                Change.add("d", 1, 1, 8, "gold", 64, 16, true),
                Change.set(Op.SET_ON, "d", 1, 2, 7, 0, 1));
        assertEquals(List.of(undo.get(0), undo.get(2)),
                RequesterUndo.notDone(undo, List.of(Code.NO_FREE_SLOT, Code.OK, Code.RATE_LIMITED)));
        assertEquals(List.of(), RequesterUndo.notDone(undo, List.of(Code.OK, Code.OK, Code.OK)));
    }

    @Test
    void whatTheServerWouldRefuseIsNotAcceptable() {
        long over = RequesterRules.MAX_BATCH + 1;
        assertTrue(Change.add("d", 1, 0, 7, "iron", 64, RequesterRules.MAX_BATCH, true).acceptable());
        assertFalse(Change.add("d", 1, 0, 7, "water", 64, over, true).acceptable());
        assertFalse(Change.add("d", 1, 0, 7, "water", RequesterRules.MAX_KEEP + 1, 1, true).acceptable());
        assertFalse(Change.<String>add("d", 1, 0, 7, null, 64, 16, true).acceptable());
        assertFalse(Change.<String>set(Op.SET_BATCH, "d", 1, 0, 7, 100, over).acceptable());
        assertTrue(Change.<String>set(Op.SET_BATCH, "d", 1, 0, 7, over, 100).acceptable());
    }
}
