package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class CalcStatsTest {
    @Test
    void ranksBySummedServerTimeIncludingUnfinishedCalculations() {
        CalcStats stats = new CalcStats();
        // A requester that re-plans: three short calculations.
        for (int i = 0; i < 3; i++) {
            stats.started("draconium by requester");
            stats.slice("draconium by requester", 40);
            stats.finished("draconium by requester", 40, "no CPU");
        }
        // One long calculation that has not finished yet.
        stats.started("infinity by terminal");
        stats.slice("infinity by terminal", 70);
        stats.slice("infinity by terminal", 80);

        List<CalcStats.Entry> top = stats.top(10);
        assertEquals(List.of("infinity by terminal", "draconium by requester"), top.stream().map(e -> e.key).toList());
        assertEquals(150, top.get(0).nanos);
        assertEquals(0, top.get(0).finished);
        assertEquals(3, top.get(1).started);
        assertEquals(40, top.get(1).maxCalcNanos);
        assertEquals(270, stats.totalNanos());
        assertEquals(4, stats.started());
        assertEquals(3, stats.finished());

        assertEquals(1, stats.top(1).size());
        stats.clear();
        assertEquals(0, stats.totalNanos());
        assertEquals(List.of(), stats.top(10));
    }
}
