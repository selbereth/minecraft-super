package com.projectinfinity.ae2statusui.net;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

class LocateReplyTest {
    @Test
    void survivesTheWire() {
        LocateReply.Spot spot = new LocateReply.Spot(new ResourceLocation("minecraft", "the_nether"),
                new BlockPos(1, -60, 3), Component.literal("Provider"), false, true,
                List.of(new LocateReply.Target(new BlockPos(1, -59, 3), Component.literal("Press"))));
        LocateReply sent = new LocateReply(7, LocateReply.Result.FOUND, 12, List.of(spot));
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        sent.write(buf);
        buf.writeInt(99); // a field from a newer version

        assertEquals(sent, LocateReply.read(buf));
        assertEquals(0, buf.readableBytes());
    }
}
