package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class PushTargetsTest {
    @Test
    void partPushesOnlyOutOfItsFace() {
        // Even if every neighbour looked like a machine, a part only pushes through its own face.
        assertEquals(List.of(Direction.EAST), PushTargets.select(Direction.EAST, null, d -> true));
        // The part face wins over any block-state direction.
        assertEquals(List.of(Direction.EAST), PushTargets.select(Direction.EAST, Direction.UP, d -> true));
    }

    @Test
    void fixedDirectionIsTheOnlyTarget() {
        assertEquals(List.of(Direction.DOWN), PushTargets.select(null, Direction.DOWN, d -> false));
    }

    @Test
    void allDirectionsKeepsOnlyMachineNeighbours() {
        // North and below are machines; east is an AE2 cable and west an interface (both filtered out by the
        // predicate), the rest is air.
        Set<Direction> machines = Set.of(Direction.NORTH, Direction.DOWN);
        List<Direction> got = PushTargets.select(null, null, machines::contains);
        assertEquals(2, got.size());
        assertTrue(got.containsAll(machines));
        assertTrue(PushTargets.select(null, null, d -> false).isEmpty());
    }
}
