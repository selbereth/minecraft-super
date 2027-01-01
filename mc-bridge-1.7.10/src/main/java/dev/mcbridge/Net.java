package dev.mcbridge;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;

/**
 * The channel between the client mod and the optional server mod: the server says it has the mod,
 * the client asks, the server answers. Loaded on dedicated servers, so no client classes here.
 * Handlers run on the network thread and only record what arrived.
 */
final class Net {
    static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel("mcbridge");
    /** A packet to the server must stay under 32767 bytes. Read requests are tiny. */
    static final int MAX_REQUEST_BYTES = 4000;
    static final int MAX_REPLY_BYTES = 400_000;

    /** Client side: requests waiting for the server's reply. */
    static final Map<Integer, CompletableFuture<String>> PENDING = new ConcurrentHashMap<>();
    /** Client side: the version of the server's mod, or null if the server we are on has none. */
    static volatile String serverVersion;

    private Net() {}

    static void init() {
        CHANNEL.registerMessage(HelloHandler.class, Hello.class, 0, Side.CLIENT);
        CHANNEL.registerMessage(RequestHandler.class, Request.class, 1, Side.SERVER);
        CHANNEL.registerMessage(ReplyHandler.class, Reply.class, 2, Side.CLIENT);
    }

    private static void write(ByteBuf buf, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        buf.writeInt(bytes.length);
        buf.writeBytes(bytes);
    }

    private static String read(ByteBuf buf, int max) {
        int length = buf.readInt();
        if (length < 0 || length > max || length > buf.readableBytes()) {
            throw new IllegalArgumentException("bad MC Bridge packet");
        }
        byte[] bytes = new byte[length];
        buf.readBytes(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public static class Hello implements IMessage {
        String version = McBridge.VERSION;

        @Override
        public void fromBytes(ByteBuf buf) {
            version = read(buf, 64);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            write(buf, version);
        }
    }

    public static class HelloHandler implements IMessageHandler<Hello, IMessage> {
        @Override
        public IMessage onMessage(Hello m, MessageContext context) {
            serverVersion = m.version;
            return null;
        }
    }

    public static class Request implements IMessage {
        int id;
        String op;
        String args;

        public Request() {}

        Request(int id, String op, String args) {
            this.id = id;
            this.op = op;
            this.args = args;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            id = buf.readInt();
            op = read(buf, 64);
            args = read(buf, MAX_REQUEST_BYTES);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(id);
            write(buf, op);
            write(buf, args);
        }
    }

    public static class RequestHandler implements IMessageHandler<Request, IMessage> {
        @Override
        public IMessage onMessage(Request m, MessageContext context) {
            // The sender comes from the connection, never from the packet.
            if (ServerApi.queue(context.getServerHandler().playerEntity, m)) return null;
            return new Reply(m.id, ServerApi.error("too many requests waiting; ask one at a time").toString());
        }
    }

    public static class Reply implements IMessage {
        int id;
        String json;

        public Reply() {}

        Reply(int id, String json) {
            this.id = id;
            this.json = json;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            id = buf.readInt();
            json = read(buf, MAX_REPLY_BYTES);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(id);
            write(buf, json);
        }
    }

    public static class ReplyHandler implements IMessageHandler<Reply, IMessage> {
        @Override
        public IMessage onMessage(Reply m, MessageContext context) {
            CompletableFuture<String> waiting = PENDING.remove(m.id);
            if (waiting != null) waiting.complete(m.json);
            return null;
        }
    }
}
