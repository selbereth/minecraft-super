package com.projectinfinity.ae2statusui.client;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.net.Net;
import com.projectinfinity.ae2statusui.net.TreeReply;
import com.projectinfinity.ae2statusui.net.TreeRequest;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import org.jetbrains.annotations.Nullable;

/** The one open crafting tree: which item, and what the server said about it. */
public final class TreeState {
    private static final long REFRESH_MS = 5_000;
    private static final long RETRY_MS = 500;
    /** Minecraft refuses a client-to-server custom payload over 32767 bytes; leave room for the channel's own bytes. */
    private static final int MAX_REQUEST_BYTES = 32_000;

    @Nullable
    private static TreeState open;

    public final int containerId;
    public final int cpuSerial;
    public final AEKey root;
    @Nullable
    public TreeReply reply;
    public final long openedMs;
    private long askedMs;

    private TreeState(int containerId, int cpuSerial, AEKey root, long nowMs) {
        this.containerId = containerId;
        this.cpuSerial = cpuSerial;
        this.root = root;
        this.openedMs = nowMs;
    }

    static TreeState open(int containerId, int cpuSerial, AEKey root, long nowMs) {
        open = new TreeState(containerId, cpuSerial, root, nowMs);
        open.refresh(nowMs);
        return open;
    }

    static void close() {
        open = null;
    }

    /**
     * Asks again now and then: a new job may have started on the CPU. Until the first answer comes, asks
     * sooner: the server ignores a request that follows the previous one too closely.
     */
    void refresh(long nowMs) {
        if (nowMs - askedMs >= (reply == null ? RETRY_MS : REFRESH_MS)) {
            askedMs = nowMs;
            TreeRequest request = new TreeRequest(containerId, root);
            if (tooBig(request)) {
                // The server would disconnect us for it. Only items with a huge data tag get here.
                reply = new TreeReply(containerId, root, TreeReply.State.UNAVAILABLE, List.of());
                return;
            }
            Net.CHANNEL.sendToServer(request);
        }
    }

    private static boolean tooBig(TreeRequest request) {
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            request.write(buf);
            return buf.readableBytes() > MAX_REQUEST_BYTES;
        } finally {
            buf.release();
        }
    }

    public static void accept(TreeReply reply) {
        if (open != null && open.containerId == reply.containerId() && open.root.equals(reply.root())) {
            open.reply = reply;
        }
    }
}
