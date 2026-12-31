package com.projectinfinity.ae2statusui.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import appeng.api.networking.crafting.CraftingSubmitErrorCode;
import appeng.crafting.execution.CraftingSubmitResult;
import com.projectinfinity.ae2statusui.logic.CalcBoard;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Records are only shown while fresh. The requester is a plain object and the item null, as no game is running. */
class RequesterWatchTest {
    @Test
    void missingItemsAreShownForAMinute() {
        Object requester = new Object();
        long before = System.currentTimeMillis();
        RequesterWatch.finished(requester, null, false, List.of(new CalcBoard.Missing<>(null, 5)));
        long after = System.currentTimeMillis();

        long fresh = before + RequesterStatus.MISSING_FRESH_MS - 1;
        assertEquals(1, RequesterWatch.info(requester, null, fresh).missing().size());
        assertEquals(0, RequesterWatch.info(requester, null, after + RequesterStatus.MISSING_FRESH_MS)
                .missing().size());
    }

    @Test
    void aRefusedJobIsShownForHalfAMinute() {
        Object requester = new Object();
        long before = System.currentTimeMillis();
        RequesterWatch.note(requester, null, CraftingSubmitResult.simpleError(CraftingSubmitErrorCode.CPU_BUSY));
        long after = System.currentTimeMillis();

        long fresh = before + RequesterStatus.SUBMIT_FRESH_MS - 1;
        assertEquals(RequesterStatus.Submit.NO_CPU, RequesterWatch.info(requester, null, fresh).submit());
        assertEquals(RequesterStatus.Submit.NONE,
                RequesterWatch.info(requester, null, after + RequesterStatus.SUBMIT_FRESH_MS).submit());
    }
}
