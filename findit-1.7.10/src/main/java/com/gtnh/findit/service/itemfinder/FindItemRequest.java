package com.gtnh.findit.service.itemfinder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import com.gtnh.findit.FindIt;
import com.gtnh.findit.FindItConfig;
import com.gtnh.findit.IStackFilter;
import com.gtnh.findit.IStackFilter.IStackFilterProvider;
import com.gtnh.findit.service.blockfinder.BlockFoundResponse;
import com.gtnh.findit.util.ProtoUtils;

import codechicken.nei.recipe.StackInfo;
import cpw.mods.fml.common.network.simpleimpl.IMessage;
import cpw.mods.fml.common.network.simpleimpl.IMessageHandler;
import cpw.mods.fml.common.network.simpleimpl.MessageContext;
import crazypants.enderio.conduit.TileConduitBundle;
import gregtech.api.metatileentity.BaseMetaPipeEntity;
import io.netty.buffer.ByteBuf;

public class FindItemRequest implements IMessage {

    private ItemStack targetStack;
    private FluidStack targetFluidStack;
    private boolean highlightingEmptyItemStacks;
    private boolean searchInGTPipes;
    private boolean searchConduits;
    /** One request per item of a group search, null for a single item. */
    private List<FindItemRequest> groupMembers;

    public FindItemRequest(ItemStack targetStack) {
        this.targetStack = targetStack;
        this.targetFluidStack = StackInfo.getFluid(targetStack);
        this.highlightingEmptyItemStacks = FindItConfig.ITEM_HIGHLIGHTING_EMPTY_ITEMSTACKS;
        this.searchInGTPipes = FindItConfig.SEARCH_IN_GT_PIPES;
        this.searchConduits = FindItConfig.SEARCH_IN_ENDERIO_CONDUITS;
    }

    public FindItemRequest() {}

    /** A request that any one of the stacks satisfies. The first stack is the one the player pointed at. */
    public FindItemRequest(List<ItemStack> stacks) {
        this(stacks.get(0));
        setGroup(stacks);
    }

    /** The searching player's settings, sent along with a group. */
    void writeOptions(NBTTagCompound tag) {
        tag.setBoolean("empty", this.highlightingEmptyItemStacks);
        tag.setBoolean("pipes", this.searchInGTPipes);
        tag.setBoolean("conduits", this.searchConduits);
    }

    void readOptions(NBTTagCompound tag) {
        this.highlightingEmptyItemStacks = tag.getBoolean("empty");
        this.searchInGTPipes = tag.getBoolean("pipes");
        this.searchConduits = tag.getBoolean("conduits");
    }

    void setGroup(List<ItemStack> stacks) {
        this.groupMembers = new ArrayList<>(stacks.size());
        for (ItemStack stack : stacks) {
            this.groupMembers.add(new FindItemRequest(stack));
        }
    }

    /** The single-item requests this one stands for: itself, or one per member of a group. */
    public List<FindItemRequest> getCandidates() {
        return this.groupMembers != null ? this.groupMembers : Collections.singletonList(this);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.targetStack = ProtoUtils.readItemStack(buf);
        this.targetFluidStack = StackInfo.getFluid(targetStack);
        this.highlightingEmptyItemStacks = buf.readBoolean();
        this.searchInGTPipes = buf.readBoolean();
        this.searchConduits = buf.readBoolean();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        ProtoUtils.writeItemStack(buf, this.targetStack);
        buf.writeBoolean(this.highlightingEmptyItemStacks);
        buf.writeBoolean(this.searchInGTPipes);
        buf.writeBoolean(this.searchConduits);
    }

    public ItemStack getStackToFind() {
        return this.targetStack;
    }

    public boolean isFluidSatisfies(FluidStack fluid) {
        if (fluid == null || !this.highlightingEmptyItemStacks && fluid.amount == 0) return false;
        if (fluid.getFluid() == FluidRegistry.WATER && fluid.amount == 0) return false;

        for (FindItemRequest candidate : getCandidates()) {
            if (candidate.targetFluidStack != null && candidate.targetFluidStack.isFluidEqual(fluid)) {
                return true;
            }
        }

        return false;
    }

    public boolean isStackSatisfies(EntityPlayer player, ItemStack stack) {
        if (stack == null || !this.highlightingEmptyItemStacks && stack.stackSize == 0) return false;

        for (IStackFilterProvider provider : FindIt.INSTANCE.pluginsList) {
            IStackFilter filter = provider.getFilter(player, stack);
            if (filter != null && filter.matches(this)) {
                return true;
            }
        }

        return false;
    }

    public boolean isTileSatisfies(EntityPlayer player, TileEntity tileEntity) {
        if (FindIt.isGregTechLoaded() && !this.searchInGTPipes && tileEntity instanceof BaseMetaPipeEntity) {
            return false;
        }

        if (FindIt.isEnderIOLoaded() && !this.searchConduits && tileEntity instanceof TileConduitBundle) {
            return false;
        }

        for (IStackFilterProvider provider : FindIt.INSTANCE.pluginsList) {
            IStackFilter filter = provider.getFilter(player, tileEntity);
            if (filter != null && filter.matches(this)) {
                return true;
            }
        }

        return false;
    }

    public static class Handler implements IMessageHandler<FindItemRequest, BlockFoundResponse> {

        @Override
        public BlockFoundResponse onMessage(FindItemRequest message, MessageContext ctx) {
            if (message.targetStack != null) {
                FindIt.getItemFindService().handleRequest(ctx.getServerHandler().playerEntity, message);
            }
            return null;
        }
    }
}
