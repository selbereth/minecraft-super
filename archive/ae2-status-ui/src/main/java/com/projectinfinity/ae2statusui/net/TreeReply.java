package com.projectinfinity.ae2statusui.net;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.Recipe;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;

/**
 * Server to client: the recipes under the asked item, nearest first.
 * Only add fields at the end, so that older and newer versions keep understanding each other.
 */
public record TreeReply(int containerId, AEKey root, State state, List<Recipe<AEKey>> recipes) {
    /** Kept well under Minecraft's 1 MiB limit for a custom packet. The deepest recipes are dropped first. */
    private static final int MAX_BYTES = 700_000;

    public enum State {
        OK,
        /** The job started before the server had this mod: some links may be missing. */
        PARTIAL,
        /** The server cannot read this CPU's job. */
        UNAVAILABLE,
        /** The list was cut to fit in one packet. */
        TRUNCATED
    }

    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(containerId);
        AEKey.writeKey(buf, root);
        int stateAt = buf.writerIndex();
        buf.writeByte(state.ordinal());
        int countAt = buf.writerIndex();
        buf.writeInt(0);
        int start = buf.writerIndex();
        int written = 0;
        for (Recipe<AEKey> r : recipes) {
            int before = buf.writerIndex();
            writeKeys(buf, r.outputs());
            buf.writeVarInt(r.inputs().size());
            for (List<AEKey> slot : r.inputs()) {
                writeKeys(buf, slot);
            }
            if (buf.writerIndex() - start > MAX_BYTES) {
                buf.writerIndex(before);
                buf.setByte(stateAt, State.TRUNCATED.ordinal());
                break;
            }
            written++;
        }
        buf.setInt(countAt, written);
    }

    public static TreeReply read(FriendlyByteBuf buf) {
        int containerId = buf.readVarInt();
        AEKey root = AEKey.readKey(buf);
        int s = buf.readByte();
        State state = s >= 0 && s < State.values().length ? State.values()[s] : State.UNAVAILABLE;
        int count = buf.readInt();
        List<Recipe<AEKey>> recipes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            List<AEKey> outputs = readKeys(buf);
            int slots = buf.readVarInt();
            List<List<AEKey>> inputs = new ArrayList<>();
            for (int j = 0; j < slots; j++) {
                inputs.add(readKeys(buf));
            }
            recipes.add(new Recipe<>(outputs, inputs));
        }
        buf.skipBytes(buf.readableBytes()); // fields from a newer version
        return new TreeReply(containerId, root, state, recipes);
    }

    private static void writeKeys(FriendlyByteBuf buf, List<AEKey> keys) {
        buf.writeVarInt(keys.size());
        for (AEKey k : keys) {
            AEKey.writeKey(buf, k);
        }
    }

    private static List<AEKey> readKeys(FriendlyByteBuf buf) {
        int n = buf.readVarInt();
        List<AEKey> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            AEKey k = AEKey.readKey(buf);
            if (k != null) {
                out.add(k);
            }
        }
        return out;
    }
}
