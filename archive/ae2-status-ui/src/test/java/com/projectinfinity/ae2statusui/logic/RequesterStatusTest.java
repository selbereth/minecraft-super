package com.projectinfinity.ae2statusui.logic;

import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Raw.EXPORT;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Raw.IDLE;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Raw.LINK;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Raw.MISSING;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Raw.PLAN;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Raw.REQUEST;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Submit.CPU_TOO_SMALL;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Submit.NONE;
import static com.projectinfinity.ae2statusui.logic.RequesterStatus.Submit.NO_CPU;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class RequesterStatusTest {
    /** Online, on, 0 of 10 in stock, craftable, no records. */
    private static RequesterStatus of(RequesterStatus.Raw raw) {
        return RequesterStatus.of(true, true, raw, 0, 10, true, false, NONE, 0);
    }

    @Test
    void eachRow() {
        assertEquals(RequesterStatus.OFFLINE, RequesterStatus.of(false, true, LINK, 0, 10, true, false, NONE, 0));
        assertEquals(RequesterStatus.CRAFTING, of(LINK));
        assertEquals(RequesterStatus.EXPORTING, of(EXPORT));
        assertEquals(RequesterStatus.OFF, RequesterStatus.of(true, false, IDLE, 0, 10, true, false, NONE, 0));
        assertEquals(RequesterStatus.CHECKING, RequesterStatus.of(true, true, IDLE, -1, 10, true, false, NONE, 0));
        assertEquals(RequesterStatus.STOCKED, RequesterStatus.of(true, true, IDLE, 10, 10, false, false, NONE, 0));
        assertEquals(RequesterStatus.NO_PATTERN,
                RequesterStatus.of(true, true, IDLE, 9, 10, false, false, NONE, 0));
        assertEquals(RequesterStatus.MISSING, of(MISSING));
        assertEquals(RequesterStatus.MISSING, RequesterStatus.of(true, true, IDLE, 0, 10, true, true, NONE, 0));
        assertEquals(RequesterStatus.NO_FREE_CPU, RequesterStatus.of(true, true, IDLE, 0, 10, true, false, NO_CPU, 0));
        assertEquals(RequesterStatus.CPU_TOO_SMALL,
                RequesterStatus.of(true, true, IDLE, 0, 10, true, false, CPU_TOO_SMALL, 0));
        assertEquals(RequesterStatus.CALCULATING, of(REQUEST));
        assertEquals(RequesterStatus.CALCULATING, of(PLAN));
        assertEquals(RequesterStatus.WAITING, of(IDLE));
    }

    @Test
    void precedence() {
        // Disabled while crafting or calculating still shows what runs.
        assertEquals(RequesterStatus.CRAFTING, RequesterStatus.of(true, false, LINK, 0, 10, true, false, NONE, 0));
        assertEquals(RequesterStatus.CALCULATING,
                RequesterStatus.of(true, false, REQUEST, 0, 10, true, false, NONE, 0));
        // A retry doesn't hide the recorded failure, until the calculation runs long.
        assertEquals(RequesterStatus.MISSING, RequesterStatus.of(true, true, PLAN, 0, 10, true, true, NONE, 5_000));
        assertEquals(RequesterStatus.CALCULATING,
                RequesterStatus.of(true, true, PLAN, 0, 10, true, true, NO_CPU, 5_001));
        // Stale records are not sent, so the retry shows as what it is.
        assertEquals(RequesterStatus.CALCULATING,
                RequesterStatus.of(true, true, REQUEST, 0, 10, true, false, NONE, 100));
        // Missing comes before a failed submit.
        assertEquals(RequesterStatus.MISSING, RequesterStatus.of(true, true, IDLE, 0, 10, true, true, NO_CPU, 0));
    }

    @Test
    void problemsAndLabels() {
        assertTrue(RequesterStatus.NO_PATTERN.problem(0));
        assertFalse(RequesterStatus.WAITING.problem(0));
        assertFalse(RequesterStatus.CALCULATING.problem(30_000));
        assertTrue(RequesterStatus.CALCULATING.problem(30_001));
        assertEquals("Crafting (off)", RequesterStatus.CRAFTING.label(false, 0));
        assertEquals("Calculating 4s", RequesterStatus.CALCULATING.label(true, 4_200));
        assertEquals("Calculating", RequesterStatus.CALCULATING.label(true, 0));
    }
}
