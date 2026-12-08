package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CalcBoardTest {
    @Test
    void runningCalculationsAreOrderedByServerTimeAndEndWithTheirResult() {
        CalcBoard<String> board = new CalcBoard<>();
        board.start(1, "draconium", 1000, "requester @ 1 2 3", true, 0, 5_000_000);
        board.start(2, "infinity", 1, "player Moe", false, 10, 1_000_000);
        board.slice(2, 50, 30_000_000, true);
        board.slice(2, 100, 30_000_000, true);
        board.slice(1, 100, 1_000_000, true);

        assertEquals(List.of(2L, 1L), board.live().stream().map(l -> l.id).toList());
        CalcBoard.Live<String> top = board.live().get(0);
        assertEquals(61_000_000, top.serverNanos);
        assertEquals(2, top.ticks);
        assertEquals(100, top.lastSeenMs);

        board.finish(1, 200, "missing items (2 kinds)", true,
                List.of(new CalcBoard.Missing<>("a", 5), new CalcBoard.Missing<>("b", 50)));
        assertFalse(board.isLive(1));
        assertTrue(board.isLive(2));
        CalcBoard.Ended<String> e = board.ended().get(0);
        assertEquals("draconium", e.key());
        assertTrue(e.failed());
        assertEquals(List.of("b", "a"), e.missing().stream().map(CalcBoard.Missing::key).toList());
        assertEquals(6_000_000, e.serverNanos());
        assertEquals(200, e.endMs());

        // Ending twice (or an unknown id) changes nothing.
        board.finish(1, 300, "plan", false, List.of());
        assertEquals(1, board.ended().size());
    }

    @Test
    void keepsTheNewestEndedAndTheLargestMissingItems() {
        CalcBoard<String> board = new CalcBoard<>();
        List<CalcBoard.Missing<String>> many = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            many.add(new CalcBoard.Missing<>("m" + i, i));
        }
        for (int i = 0; i < CalcBoard.MAX_ENDED + 5; i++) {
            board.start(i, "k" + i, 1, "s", false, i, 0);
            board.finish(i, i, "r", false, many);
        }
        List<CalcBoard.Ended<String>> ended = board.ended();
        assertEquals(CalcBoard.MAX_ENDED, ended.size());
        assertEquals("k" + (CalcBoard.MAX_ENDED + 4), ended.get(0).key());
        assertEquals(CalcBoard.MAX_MISSING, ended.get(0).missing().size());
        assertEquals("m19", ended.get(0).missing().get(0).key());
    }

    @Test
    void recentShareCountsOnlyTheLastMinute() {
        CalcBoard<String> board = new CalcBoard<>();
        board.start(1, "k", 1, "s", false, 0, 0);
        board.slice(1, 1_000, 6_000_000_000L, true); // 6 s of server time at t = 1 s
        assertEquals(0.1, board.recentShare(30_000), 1e-9);
        board.slice(1, 70_000, 3_000_000_000L, true); // the first slice has left the window by now
        assertEquals(0.05, board.recentShare(70_000), 1e-9);
        assertEquals(List.of(), board.unseenSince(70_000));
        assertEquals(1, board.unseenSince(70_001).size());
    }

    @Test
    void dropForgetsWithoutEndingAndClearEmptiesAll() {
        CalcBoard<String> b = new CalcBoard<>();
        b.start(1, "a", 1, "src", false, 0, 0);
        b.start(2, "b", 1, "src", false, 0, 1_000_000);
        b.drop(1);
        org.junit.jupiter.api.Assertions.assertFalse(b.isLive(1));
        org.junit.jupiter.api.Assertions.assertTrue(b.ended().isEmpty());
        b.finish(2, 10, "ok", false, java.util.List.of());
        b.clear();
        org.junit.jupiter.api.Assertions.assertTrue(b.live().isEmpty() && b.ended().isEmpty());
        org.junit.jupiter.api.Assertions.assertEquals(0.0, b.recentShare(10));
    }
}
