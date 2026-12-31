package dev.autodump;

import java.util.HashSet;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

import net.minecraft.entity.player.EntityPlayerMP;

import cpw.mods.fml.common.network.ByteBufUtils;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import io.netty.buffer.ByteBuf;

/**
 * Two messages: the server says it has the mod, and the client asks it to dump. Handlers run on the network thread, so
 * they only record what arrived.
 */
final class Net {

    static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel("autodump");
    static final Queue<Pending> REQUESTS = new ConcurrentLinkedQueue<Pending>();
    /** Client side: the server we are on has the mod. */
    static volatile boolean serverHasMod;

    private static final int MAX_IDS = 256;

    static void init() {
        CHANNEL.registerMessage(HelloHandler.class, Hello.class, 0, Side.CLIENT);
        CHANNEL.registerMessage(RequestHandler.class, Request.class, 1, Side.SERVER);
    }

    public static class Hello implements IMessage {

        @Override
        public void fromBytes(ByteBuf buf) {}

        @Override
        public void toBytes(ByteBuf buf) {}
    }

    public static class HelloHandler implements IMessageHandler<Hello, IMessage> {

        @Override
        public IMessage onMessage(Hello message, MessageContext context) {
            serverHasMod = true;
            return null;
        }
    }

    public static class Request implements IMessage {

        Rules rules;

        public Request() {}

        Request(Rules rules) {
            this.rules = rules;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            rules = new Rules();
            rules.range = buf.readInt();
            rules.includeHotbar = buf.readBoolean();
            rules.matchDamage = buf.readBoolean();
            rules.matchNbt = buf.readBoolean();
            rules.ignoreDamage = read(buf);
            rules.ignoreNbt = read(buf);
            rules.neverDump = read(buf);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeInt(rules.range);
            buf.writeBoolean(rules.includeHotbar);
            buf.writeBoolean(rules.matchDamage);
            buf.writeBoolean(rules.matchNbt);
            write(buf, rules.ignoreDamage);
            write(buf, rules.ignoreNbt);
            write(buf, rules.neverDump);
        }

        private static void write(ByteBuf buf, Set<String> ids) {
            int count = Math.min(ids.size(), MAX_IDS);
            buf.writeShort(count);
            for (String id : ids) {
                if (count-- == 0) break;
                ByteBufUtils.writeUTF8String(buf, id);
            }
        }

        private static Set<String> read(ByteBuf buf) {
            int count = Math.min(buf.readUnsignedShort(), MAX_IDS);
            Set<String> ids = new HashSet<String>();
            for (int i = 0; i < count; i++) ids.add(ByteBufUtils.readUTF8String(buf));
            return ids;
        }
    }

    public static class RequestHandler implements IMessageHandler<Request, IMessage> {

        @Override
        public IMessage onMessage(Request message, MessageContext context) {
            REQUESTS.add(new Pending(context.getServerHandler().playerEntity, message.rules));
            return null;
        }
    }

    static final class Pending {

        final EntityPlayerMP player;
        final Rules rules;

        Pending(EntityPlayerMP player, Rules rules) {
            this.player = player;
            this.rules = rules;
        }
    }
}
