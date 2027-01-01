package com.gtnh.findit.service.itemfinder;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.CompressedStreamTools;
import net.minecraft.nbt.NBTSizeTracker;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;

import com.gtnh.findit.FindIt;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import cpw.mods.fml.common.network.NetworkRegistry;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import cpw.mods.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import io.netty.buffer.ByteBuf;

/**
 * Search for any item of a NEI collapsible group. It has its own channel so that the original messages are unchanged:
 * the server says hello when a player joins, and a client only sends a group to a server that did. A client without
 * this channel ignores the hello.
 */
public class GroupSearchNetwork {

    public static final SimpleNetworkWrapper CHANNEL = NetworkRegistry.INSTANCE.newSimpleChannel("finditgroup");

    /** Room left under the 32767 bytes a client may send in one packet. */
    private static final int MAX_BYTES = 30000;
    private static final int MAX_ITEMS = 2048;

    static void register() {
        CHANNEL.registerMessage(Request.Handler.class, Request.class, 0, Side.SERVER);
        CHANNEL.registerMessage(Hello.Handler.class, Hello.class, 1, Side.CLIENT);
        CHANNEL.registerMessage(Found.Handler.class, Found.class, 2, Side.CLIENT);
        FMLCommonHandler.instance().bus().register(new Events());
    }

    public static class Events {

        @SubscribeEvent
        public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
            if (event.player instanceof EntityPlayerMP player) {
                CHANNEL.sendTo(new Hello(), player);
            }
        }

        @SubscribeEvent
        public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
            ClientItemFindService.getInstance().setServerSearchesGroups(false);
        }
    }

    public static class Request implements IMessage {

        private byte[] data;
        private int size;

        public Request() {}

        /** As many of the stacks, from the start of the list, as fit in one packet. */
        static Request of(List<ItemStack> stacks) {
            Request request = new Request();
            request.size = Math.min(stacks.size(), MAX_ITEMS);
            request.data = encode(stacks.subList(0, request.size));
            while (request.data.length > MAX_BYTES && request.size > 1) {
                request.size /= 2;
                request.data = encode(stacks.subList(0, request.size));
            }
            return request;
        }

        int size() {
            return this.size;
        }

        private static byte[] encode(List<ItemStack> stacks) {
            NBTTagList list = new NBTTagList();
            for (ItemStack stack : stacks) {
                list.appendTag(stack.writeToNBT(new NBTTagCompound()));
            }
            NBTTagCompound tag = new NBTTagCompound();
            tag.setTag("items", list);
            new FindItemRequest(stacks.get(0)).writeOptions(tag);
            try {
                return CompressedStreamTools.compress(tag);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        }

        /** The group request as the server searches it, or null if the message holds no items. */
        FindItemRequest decode() {
            List<ItemStack> stacks = new ArrayList<>();
            try {
                NBTTagCompound tag = CompressedStreamTools.func_152457_a(this.data, new NBTSizeTracker(2097152L));
                NBTTagList list = tag.getTagList("items", 10);
                for (int i = 0; i < list.tagCount() && stacks.size() < MAX_ITEMS; i++) {
                    ItemStack stack = ItemStack.loadItemStackFromNBT(list.getCompoundTagAt(i));
                    if (stack != null) {
                        stacks.add(stack);
                    }
                }
                if (!stacks.isEmpty()) {
                    FindItemRequest request = new FindItemRequest(stacks.get(0));
                    request.setGroup(stacks);
                    request.readOptions(tag);
                    return request;
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
            return null;
        }

        @Override
        public void fromBytes(ByteBuf buf) {
            this.data = new byte[buf.readableBytes()];
            buf.readBytes(this.data);
        }

        @Override
        public void toBytes(ByteBuf buf) {
            buf.writeBytes(this.data);
        }

        public static class Handler implements IMessageHandler<Request, IMessage> {

            @Override
            public IMessage onMessage(Request message, MessageContext ctx) {
                FindItemRequest request = message.decode();
                if (request != null) {
                    FindIt.getItemFindService().handleGroupRequest(ctx.getServerHandler().playerEntity, request);
                }
                return null;
            }
        }
    }

    public static class Hello implements IMessage {

        @Override
        public void fromBytes(ByteBuf buf) {}

        @Override
        public void toBytes(ByteBuf buf) {}

        public static class Handler implements IMessageHandler<Hello, IMessage> {

            @Override
            @SideOnly(Side.CLIENT)
            public IMessage onMessage(Hello message, MessageContext ctx) {
                ClientItemFindService.getInstance().setServerSearchesGroups(true);
                return null;
            }
        }
    }

    public static class Found implements IMessage {

        @Override
        public void fromBytes(ByteBuf buf) {}

        @Override
        public void toBytes(ByteBuf buf) {}

        public static class Handler implements IMessageHandler<Found, IMessage> {

            @Override
            @SideOnly(Side.CLIENT)
            public IMessage onMessage(Found message, MessageContext ctx) {
                ClientItemFindService.getInstance().handleGroupResponse(Minecraft.getMinecraft().thePlayer);
                return null;
            }
        }
    }
}
