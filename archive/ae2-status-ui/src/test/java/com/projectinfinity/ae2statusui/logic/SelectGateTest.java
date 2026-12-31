package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SelectGateTest {
    @Test
    void packetsBeforeAnySelectionPass() {
        SelectGate gate = new SelectGate();
        assertTrue(gate.accept(true, 0));
        assertTrue(gate.accept(false, 10));
    }

    @Test
    void latePacketsOfTheOldCpuAreDroppedUntilTheNewFullStatus() {
        SelectGate gate = new SelectGate();
        gate.selected(1_000);
        // Incremental updates still on their way for the previous CPU.
        assertFalse(gate.accept(false, 1_010));
        assertFalse(gate.accept(false, 1_050));
        // The server switched and sent the new CPU's full status.
        assertTrue(gate.accept(true, 1_100));
        assertTrue(gate.accept(false, 1_200), "updates after the new full status belong to the new CPU");
    }

    @Test
    void quickSuccessiveClicksWaitForTheLastFullStatus() {
        SelectGate gate = new SelectGate();
        gate.selected(1_000); // CPU A
        gate.selected(1_100); // CPU B, before A's full status arrived
        assertFalse(gate.accept(true, 1_150), "A's full status is not for the CPU now selected");
        assertFalse(gate.accept(false, 1_160));
        assertTrue(gate.accept(true, 1_250));
    }

    @Test
    void givesUpWaitingWhenNoFullStatusArrives() {
        SelectGate gate = new SelectGate();
        gate.selected(1_000);
        assertFalse(gate.accept(false, 1_000 + SelectGate.TIMEOUT_MS));
        assertTrue(gate.accept(false, 1_001 + SelectGate.TIMEOUT_MS));
    }
}
