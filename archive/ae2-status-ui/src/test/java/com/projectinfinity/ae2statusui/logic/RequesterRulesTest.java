package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import java.util.List;
import org.junit.jupiter.api.Test;

class RequesterRulesTest {
    private static final RequesterRules.Slot FREE = new RequesterRules.Slot(true, RequesterStatus.Raw.IDLE, 0);
    private static final RequesterRules.Slot USED = new RequesterRules.Slot(false, RequesterStatus.Raw.IDLE, 0);

    @Test
    void range() {
        // The block at (16, 0, 0) has its centre exactly 16 from a player at (0.5, 0.5, 0.5).
        assertTrue(RequesterRules.inRange(16, true, 0.5, 0.5, 0.5, 16, 0, 0));
        assertFalse(RequesterRules.inRange(16, true, 0.49, 0.5, 0.5, 16, 0, 0));
        assertFalse(RequesterRules.inRange(16, false, 0.5, 0.5, 0.5, 0, 0, 0));
        assertTrue(RequesterRules.inRange(0, false, 0, 0, 0, 100_000, 0, 0));
    }

    @Test
    void bounds() {
        assertFalse(RequesterRules.validKeep(0));
        assertTrue(RequesterRules.validKeep(1_000_000_000_000_000L));
        assertFalse(RequesterRules.validKeep(1_000_000_000_000_001L));
        assertTrue(RequesterRules.validBatch(16_777_216));
        assertFalse(RequesterRules.validBatch(16_777_217));
        assertFalse(RequesterRules.validBatch(0));
    }

    @Test
    void staleAndBadSets() {
        assertEquals(Code.OK, RequesterRules.checkSet(Op.SET_KEEP, false, 5, 5, 10, 10, 20));
        assertEquals(Code.CHANGED, RequesterRules.checkSet(Op.SET_KEEP, false, 5, 6, 10, 10, 20));
        assertEquals(Code.CHANGED, RequesterRules.checkSet(Op.SET_KEEP, false, 5, 5, 11, 10, 20));
        assertEquals(Code.CHANGED, RequesterRules.checkSet(Op.SET_KEEP, true, 0, 0, 0, 0, 20));
        assertEquals(Code.BAD_VALUE, RequesterRules.checkSet(Op.SET_KEEP, false, 5, 5, 10, 10, 0));
        assertEquals(Code.BAD_VALUE, RequesterRules.checkSet(Op.SET_BATCH, false, 5, 5, 1, 1, 16_777_217));
        assertEquals(Code.BAD_VALUE, RequesterRules.checkSet(Op.SET_ON, false, 5, 5, 1, 1, 2));
    }

    @Test
    void removeIsLockedOnlyForRunningJobs() {
        for (RequesterStatus.Raw raw : RequesterStatus.Raw.values()) {
            boolean running = raw == RequesterStatus.Raw.LINK || raw == RequesterStatus.Raw.EXPORT;
            assertEquals(running ? Code.LOCKED : Code.OK, RequesterRules.checkRemove(false, 5, 5, raw), raw.name());
        }
        assertEquals(Code.CHANGED, RequesterRules.checkRemove(false, 5, 6, RequesterStatus.Raw.IDLE));
        assertEquals(Code.CHANGED, RequesterRules.checkRemove(true, 5, 5, RequesterStatus.Raw.IDLE));
    }

    @Test
    void addNeedsAnEmptyIdleUnbufferedSlot() {
        RequesterRules.Slot calculating = new RequesterRules.Slot(true, RequesterStatus.Raw.PLAN, 0);
        RequesterRules.Slot buffered = new RequesterRules.Slot(true, RequesterStatus.Raw.IDLE, 3);
        assertEquals(Code.OK, RequesterRules.checkAdd(FREE, 1, 1));
        assertEquals(Code.CHANGED, RequesterRules.checkAdd(USED, 1, 1));
        assertEquals(Code.BAD_VALUE, RequesterRules.checkAdd(FREE, 0, 1));
        assertEquals(Code.NO_FREE_SLOT, RequesterRules.checkAdd(calculating, 1, 1));
        assertEquals(Code.NO_FREE_SLOT, RequesterRules.checkAdd(buffered, 1, 1));

        assertEquals(new RequesterRules.Pick(2, 2), RequesterRules.firstFree(List.of(
                new RequesterRules.Requester(30, true, List.of(FREE)),
                new RequesterRules.Requester(1, false, List.of(FREE)),
                new RequesterRules.Requester(20, true, List.of(USED, calculating, FREE)),
                new RequesterRules.Requester(10, true, List.of(USED, buffered)))));
        assertNull(RequesterRules.firstFree(List.of(new RequesterRules.Requester(1, true, List.of(USED)))));
    }

    @Test
    void bucketRefills() {
        RequesterRules.Bucket bucket = new RequesterRules.Bucket(20, 5_000);
        for (int i = 0; i < 20; i++) {
            assertTrue(bucket.take(1_000_000));
        }
        assertFalse(bucket.take(1_000_000));
        assertFalse(bucket.take(1_000_100));
        assertTrue(bucket.take(1_000_250));
        assertFalse(bucket.take(1_000_250));
        int n = 0;
        while (bucket.take(2_000_000)) {
            n++;
        }
        assertEquals(20, n);
    }
}
