package com.projectinfinity.ae2statusui.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import com.projectinfinity.ae2statusui.logic.RequesterUndo.Change;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class RequesterPacketsTest {
    private static final ResourceLocation DIM = new ResourceLocation("minecraft", "overworld");

    private static <T> T roundTrip(T message, BiConsumer<T, FriendlyByteBuf> write,
                                   Function<FriendlyByteBuf, T> read) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        write.accept(message, buf);
        buf.writeInt(42); // a field from a newer version must be skipped
        T back = read.apply(buf);
        assertEquals(0, buf.readableBytes());
        return back;
    }

    private static int size(RequesterEdit edit) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        edit.write(buf);
        return buf.readableBytes();
    }

    private static RequesterList.Row row(int slot, long stock) {
        return new RequesterList.Row(0, slot, null, -123456789, 10_000, 16_777_216, true, RequesterStatus.Raw.EXPORT,
                stock, true, RequesterStatus.Submit.CPU_TOO_SMALL, 4_200,
                List.of(new RequesterList.Missing(null, 64)));
    }

    @Test
    void query() {
        RequesterQuery query = new RequesterQuery(3, true);
        assertEquals(query, roundTrip(query, RequesterQuery::write, RequesterQuery::read));
    }

    @Test
    void list() {
        RequesterList list = new RequesterList(3, true, 1, 27, false,
                List.of(new RequesterList.Requester(DIM, new BlockPos(1, -60, 3), "ME Requester", true, 16, 14)),
                List.of(row(0, -1), row(15, 0), row(63, Long.MAX_VALUE - 1)));
        assertEquals(list, roundTrip(list, RequesterList::write, RequesterList::read));
    }

    @Test
    void summaryIsOnlyTheHeader() {
        RequesterList summary = new RequesterList(3, false, 10, 18, false, List.of(), List.of());
        assertEquals(summary, roundTrip(summary, RequesterList::write, RequesterList::read));
    }

    @Test
    void hugeListIsCutAndSaysSo() {
        List<RequesterList.Row> rows = Collections.nCopies(100_000, row(1, 5));
        RequesterList back = roundTrip(new RequesterList(3, true, 1, 0, false, List.of(), rows),
                RequesterList::write, RequesterList::read);
        assertTrue(back.truncated());
        assertTrue(back.rows().size() > 10_000 && back.rows().size() < 100_000);
    }

    @Test
    void edit() {
        RequesterEdit edit = new RequesterEdit(3, 9, List.of(DIM), List.of(
                new RequesterEdit.Entry(0, -5, 1, Op.SET_ON, 7, 1, 0, null, 0, 0, false),
                new RequesterEdit.Entry(0, -5, 2, Op.SET_KEEP, 7, 10, 20, null, 0, 0, false),
                new RequesterEdit.Entry(0, -5, 3, Op.SET_BATCH, 7, 1, 64, null, 0, 0, false),
                new RequesterEdit.Entry(0, -5, 63, Op.REMOVE, -7, 0, 0, null, 0, 0, false),
                new RequesterEdit.Entry(-1, 0, -1, Op.ADD, 0, 0, 0, null, 1_000, 64, true)));
        assertEquals(edit, roundTrip(edit, RequesterEdit::write, RequesterEdit::read));
    }

    @Test
    void fullEditFitsAServerboundPacket() {
        List<ResourceLocation> dims = Collections.nCopies(RequesterEdit.MAX_DIMS,
                new ResourceLocation("some_long_mod_name", "some_long_dimension_name"));
        List<RequesterEdit.Entry> entries = Collections.nCopies(RequesterEdit.MAX_ENTRIES, new RequesterEdit.Entry(
                7, Long.MIN_VALUE, 63, Op.SET_KEEP, -1, Long.MAX_VALUE, Long.MAX_VALUE, null, 0, 0, false));
        assertTrue(size(new RequesterEdit(Integer.MAX_VALUE, -1, dims, entries)) < 32_767);
    }

    @Test
    void manyChangesAreSplitInOrder() {
        List<Change<AEKey>> changes = new ArrayList<>();
        for (int i = 0; i < 300; i++) {
            changes.add(Change.set(Op.SET_ON, "minecraft:overworld", i, 0, 7, 1, 0));
        }
        changes.add(Change.addFirstFree(0, null, 5, 1, true));
        List<RequesterEdit> packets = RequesterEdit.split(3, 10, List.of("minecraft:the_nether"), changes);
        assertEquals(2, packets.size());
        assertEquals(List.of(10, 11), packets.stream().map(RequesterEdit::opId).toList());
        assertEquals(List.of(256, 45), packets.stream().map(p -> p.entries().size()).toList());
        assertEquals(List.of(DIM, new ResourceLocation("minecraft", "the_nether")), packets.get(0).dims());
        assertEquals(256, packets.get(1).entries().get(0).pos());
        assertEquals(-1, packets.get(1).entries().get(44).dimIndex());
        assertTrue(RequesterEdit.split(3, 1, List.of(), List.of()).isEmpty());
    }

    @Test
    void reply() {
        RequesterEditReply reply = new RequesterEditReply(3, 9, List.of(
                new RequesterEditReply.Result(Code.OK, 0, -5, 1, -123456),
                new RequesterEditReply.Result(Code.NO_FREE_SLOT, -1, 0, -1),
                new RequesterEditReply.Result(Code.FAILED, 7, Long.MIN_VALUE, 63)));
        assertEquals(reply, roundTrip(reply, RequesterEditReply::write, RequesterEditReply::read));
    }

    @Test
    void rateLimitAnswersEveryEntry() {
        RequesterEdit edit = new RequesterEdit(3, 9, List.of(DIM), Collections.nCopies(3,
                new RequesterEdit.Entry(0, 4, 2, Op.REMOVE, 7, 0, 0, null, 0, 0, false)));
        RequesterEditReply reply = RequesterEditReply.all(edit, Code.RATE_LIMITED);
        assertEquals(9, reply.opId());
        assertEquals(Collections.nCopies(3, new RequesterEditReply.Result(Code.RATE_LIMITED, 0, 4, 2)),
                reply.results());
    }
}
