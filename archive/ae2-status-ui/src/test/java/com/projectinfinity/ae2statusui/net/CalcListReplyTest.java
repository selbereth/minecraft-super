package com.projectinfinity.ae2statusui.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;

class CalcListReplyTest {
    private static CalcListReply roundTrip(CalcListReply reply) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        reply.write(buf);
        buf.writeInt(42); // a field from a newer version must be skipped
        CalcListReply back = CalcListReply.read(buf);
        assertEquals(0, buf.readableBytes());
        return back;
    }

    @Test
    void roundTripKeepsEverything() {
        CalcListReply reply = new CalcListReply(true, 0.25,
                List.of(new CalcListReply.Running(7, null, 100_000, "merequester:requester @ x 1 2 3", true, 5000,
                        1234, 40, true)),
                List.of(new CalcListReply.Done(3, null, 9, "player Sam", 1000, 2000, 30, "missing items (1 kinds)",
                        true, List.of(new CalcListReply.Item(null, 64)))),
                "Cancelled.", 250,
                List.of(new CalcListReply.Probe(7, 3, 50_000, true, 1_234_567, List.of(
                        new CalcListReply.Hot(null, 900_000, 450_000, 2),
                        new CalcListReply.Hot(null, 12, 0, -1)))));
        assertEquals(reply, roundTrip(reply));
    }

    @Test
    void replyFromServerBeforeProbesReadsWithNone() {
        CalcListReply reply = new CalcListReply(true, 0.5, List.of(), List.of(), "", 3, List.of());
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        reply.write(buf);
        buf.writerIndex(buf.writerIndex() - 4); // 0.4.0 ended right after runningTotal
        CalcListReply back = CalcListReply.read(buf);
        assertEquals(reply, back);
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void longTextIsClippedAndHugeListsAreCut() {
        String longSource = "s".repeat(1000);
        List<CalcListReply.Done> done = new ArrayList<>();
        for (int i = 0; i < 5000; i++) {
            done.add(new CalcListReply.Done(i, null, 1, longSource, 0, 0, 0, longSource, false, List.of()));
        }
        CalcListReply back = roundTrip(new CalcListReply(true, 0, List.of(), done, "", 0, List.of()));
        assertTrue(back.done().size() < 5000 && back.done().size() > 100);
        assertEquals(256, back.done().get(0).source().length());
        assertTrue(back.done().get(0).source().endsWith("..."));
    }

    @Test
    void deniedIsEmpty() {
        // A server before 0.8.4 answers a player who is not an operator like this.
        CalcListReply back = roundTrip(new CalcListReply(false, 0, List.of(), List.of(), "", 0, List.of()));
        assertEquals(false, back.allowed());
        assertTrue(back.running().isEmpty() && back.done().isEmpty());
    }
}
