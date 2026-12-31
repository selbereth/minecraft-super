package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PushWhyTest {
    @Test
    void theProviderClosestToWorkingWins() {
        assertEquals(PushWhy.BUSY, PushWhy.best(PushWhy.OFFLINE, PushWhy.BUSY));
        assertEquals(PushWhy.BUSY, PushWhy.best(PushWhy.BUSY, PushWhy.NOT_EMPTY));
        assertEquals(PushWhy.OFFLINE, PushWhy.best(null, PushWhy.OFFLINE));
        assertEquals(PushWhy.OFFLINE, PushWhy.best(PushWhy.OFFLINE, null));
    }

    @Test
    void unknownIdsFromANewerServerAreDropped() {
        assertNull(PushWhy.byId(-1));
        assertNull(PushWhy.byId(PushWhy.values().length));
        assertEquals(PushWhy.READY, PushWhy.byId(0));
    }

    @Test
    void aReasonShowsOnlyOnceTheRowHasBeenStillForAWhile() {
        assertFalse(PushWhy.WONT_TAKE.showsOnRow(0, 5, true, Stall.GREEN_MS - 1));
        assertTrue(PushWhy.WONT_TAKE.showsOnRow(0, 5, true, Stall.GREEN_MS));
        // no change watched yet, so the row did not "just change"
        assertTrue(PushWhy.WONT_TAKE.showsOnRow(0, 5, false, 0));
    }

    @Test
    void onlyAPartSentCraftShowsOnARowThatIsOutInAMachine() {
        assertTrue(PushWhy.CLEARING.showsOnRow(1, 0, true, Stall.STUCK_MS));
        assertTrue(PushWhy.CLEARING.showsOnRow(1, 5, true, Stall.STUCK_MS));
        assertFalse(PushWhy.CLEARING.showsOnRow(0, 0, true, Stall.STUCK_MS));
        assertFalse(PushWhy.WONT_TAKE.showsOnRow(1, 5, true, Stall.STUCK_MS));
    }

    @Test
    void anyCheckedVerdictBeatsAProviderThatCannotBeChecked() {
        for (PushWhy checked : PushWhy.values()) {
            if (checked.ordinal() <= PushWhy.OFFLINE.ordinal()) {
                assertEquals(checked, PushWhy.best(PushWhy.UNCHECKED, checked));
            }
        }
    }
}
