package com.projectinfinity.ae2statusui.net;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

/**
 * Server to client: every provider found for the item. The server names the machines too, so the client needs
 * none of those chunks loaded.
 *
 * @param total how many providers there are; {@code spots} holds at most {@link #MAX_SPOTS} of them
 */
public record LocateReply(int containerId, Result result, int total, List<Spot> spots) {
    public static final int MAX_SPOTS = 8;
    private static final int MAX_TARGETS = 6;

    public enum Result {
        FOUND,
        /** Nothing on the network has a pattern for the item right now. */
        NONE,
        /** The open screen's network could not be reached or read. */
        UNAVAILABLE
    }

    public record Target(BlockPos pos, Component name) {
    }

    /**
     * @param name    the provider block or part
     * @param online  powered and has a channel
     * @param emitter a level emitter asked to craft, not a pattern
     * @param targets the machines it pushes into; empty when the provider is the machine or nothing is there
     */
    public record Spot(ResourceLocation dim, BlockPos pos, Component name, boolean online, boolean emitter,
                       List<Target> targets) {
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        buf.writeEnum(result);
        buf.writeVarInt(total);
        buf.writeVarInt(spots.size());
        for (Spot s : spots) {
            buf.writeResourceLocation(s.dim());
            buf.writeBlockPos(s.pos());
            buf.writeComponent(s.name());
            buf.writeBoolean(s.online());
            buf.writeBoolean(s.emitter());
            buf.writeVarInt(s.targets().size());
            for (Target t : s.targets()) {
                buf.writeBlockPos(t.pos());
                buf.writeComponent(t.name());
            }
        }
    }

    public static LocateReply read(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        Result result = buf.readEnum(Result.class);
        int total = buf.readVarInt();
        int n = Math.min(buf.readVarInt(), MAX_SPOTS);
        List<Spot> spots = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ResourceLocation dim = buf.readResourceLocation();
            BlockPos pos = buf.readBlockPos();
            Component name = buf.readComponent();
            boolean online = buf.readBoolean();
            boolean emitter = buf.readBoolean();
            int m = Math.min(buf.readVarInt(), MAX_TARGETS);
            List<Target> targets = new ArrayList<>();
            for (int j = 0; j < m; j++) {
                targets.add(new Target(buf.readBlockPos(), buf.readComponent()));
            }
            spots.add(new Spot(dim, pos, name, online, emitter, targets));
        }
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new LocateReply(containerId, result, total, spots);
    }
}
