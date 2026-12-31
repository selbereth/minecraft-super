package dev.autodump;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import net.minecraft.block.Block;
import net.minecraft.block.BlockChest;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.inventory.IInventory;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import cpw.mods.fml.common.eventhandler.Event;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;

/** Moves a player's items into nearby chests on the server, so it is not limited by how far a chest can be opened. */
public class ServerDumper {

    private static final int COOLDOWN = 10;

    private final int maxRange;
    private final Map<EntityPlayerMP, Integer> lastUse = new WeakHashMap<EntityPlayerMP, Integer>();

    ServerDumper(File configFile) {
        Configuration config = new Configuration(configFile);
        config.load();
        maxRange = config.getInt("maxRange", "server", 20, 0, 20,
            "Farthest range this server allows a player to dump to. 0 turns the server side off.");
        if (config.hasChanged()) config.save();
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (maxRange > 0 && event.player instanceof EntityPlayerMP) {
            Net.CHANNEL.sendTo(new Net.Hello(), (EntityPlayerMP) event.player);
        }
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Net.Pending pending;
        while ((pending = Net.REQUESTS.poll()) != null) dump(pending.player, pending.rules);
    }

    private void dump(EntityPlayerMP player, Rules rules) {
        MinecraftServer server = MinecraftServer.getServer();
        if (maxRange == 0 || !server.getConfigurationManager().playerEntityList.contains(player)) return;
        // Not while dead or with a container open.
        if (!player.isEntityAlive() || player.openContainer != player.inventoryContainer) return;
        Integer last = lastUse.get(player);
        int now = server.getTickCounter();
        if (last != null && now - last < COOLDOWN) return;
        lastUse.put(player, now);

        int moved = 0;
        List<IInventory> chests = findChests(player, Math.min(rules.range, maxRange));
        for (IInventory chest : chests) moved += transfer(player, chest, rules);
        if (moved > 0) player.inventoryContainer.detectAndSendChanges();
        say(player, chests.isEmpty() ? "No chests to open." : "Moved " + moved + " item(s).");
    }

    /** Chests the player may open within range, nearest first. A double chest appears once. */
    private List<IInventory> findChests(final EntityPlayerMP player, int range) {
        World world = player.worldObj;
        List<TileEntity> near = new ArrayList<TileEntity>();
        for (Object object : new ArrayList<Object>(world.loadedTileEntityList)) {
            TileEntity tile = (TileEntity) object;
            if (tile.isInvalid() || !(tile instanceof IInventory)
                || !tile.getClass().getSimpleName().contains("Chest")) continue;
            int dx = Math.abs(tile.xCoord - floor(player.posX));
            int dy = Math.abs(tile.yCoord - floor(player.boundingBox.minY));
            int dz = Math.abs(tile.zCoord - floor(player.posZ));
            if (Math.max(dx, Math.max(dy, dz)) <= range) near.add(tile);
        }
        Collections.sort(near, new Comparator<TileEntity>() {

            @Override
            public int compare(TileEntity a, TileEntity b) {
                return Double.compare(
                    player.getDistanceSq(a.xCoord + 0.5, a.yCoord + 0.5, a.zCoord + 0.5),
                    player.getDistanceSq(b.xCoord + 0.5, b.yCoord + 0.5, b.zCoord + 0.5));
            }
        });

        List<IInventory> chests = new ArrayList<IInventory>();
        Set<String> done = new HashSet<String>();
        for (TileEntity tile : near) {
            int x = tile.xCoord;
            int y = tile.yCoord;
            int z = tile.zCoord;
            if (done.contains(x + "," + y + "," + z)) continue;
            Block block = world.getBlock(x, y, z);
            IInventory inventory = (IInventory) tile;
            boolean allowed = mayOpen(player, x, y, z);
            if (block instanceof BlockChest) {
                // Null when a block or a cat keeps the lid shut.
                inventory = ((BlockChest) block).func_149951_m(world, x, y, z);
                int[][] sides = { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } };
                for (int[] side : sides) {
                    if (world.getBlock(x + side[0], y, z + side[1]) != block) continue;
                    done.add((x + side[0]) + "," + y + "," + (z + side[1]));
                    allowed &= mayOpen(player, x + side[0], y, z + side[1]);
                }
            }
            if (allowed && inventory != null) chests.add(inventory);
        }
        return chests;
    }

    /** Asks what a right-click would: spawn protection, then claims and other mods through the Forge event. */
    private static boolean mayOpen(EntityPlayerMP player, int x, int y, int z) {
        if (MinecraftServer.getServer().isBlockProtected(player.worldObj, x, y, z, player)) return false;
        PlayerInteractEvent event = ForgeEventFactory.onPlayerInteract(
            player, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK, x, y, z, 1, player.worldObj);
        return !event.isCanceled() && event.useBlock != Event.Result.DENY;
    }

    private static int transfer(EntityPlayerMP player, IInventory chest, Rules rules) {
        List<ItemStack> stored = new ArrayList<ItemStack>();
        for (int i = 0; i < chest.getSizeInventory(); i++) {
            if (chest.getStackInSlot(i) != null) stored.add(chest.getStackInSlot(i).copy());
        }
        int moved = 0;
        ItemStack[] mine = player.inventory.mainInventory;
        for (int slot = rules.includeHotbar ? 0 : 9; slot < mine.length; slot++) {
            ItemStack stack = mine[slot];
            if (stack == null || rules.keeps(stack)) continue;
            for (ItemStack other : stored) {
                if (!rules.matches(stack, other)) continue;
                moved += insert(chest, stack);
                if (stack.stackSize <= 0) mine[slot] = null;
                break;
            }
        }
        if (moved > 0) chest.markDirty();
        return moved;
    }

    /** Fills matching stacks first, then empty slots. Takes what fits out of the given stack. */
    private static int insert(IInventory chest, ItemStack stack) {
        int before = stack.stackSize;
        int limit = Math.min(stack.getMaxStackSize(), chest.getInventoryStackLimit());
        for (int i = 0; i < chest.getSizeInventory() && stack.stackSize > 0; i++) {
            ItemStack there = chest.getStackInSlot(i);
            if (there == null || !there.isItemEqual(stack) || !ItemStack.areItemStackTagsEqual(there, stack)
                || !chest.isItemValidForSlot(i, stack)) continue;
            int count = Math.min(stack.stackSize, limit - there.stackSize);
            if (count <= 0) continue;
            there.stackSize += count;
            stack.stackSize -= count;
        }
        for (int i = 0; i < chest.getSizeInventory() && stack.stackSize > 0; i++) {
            if (chest.getStackInSlot(i) != null || !chest.isItemValidForSlot(i, stack)) continue;
            chest.setInventorySlotContents(i, stack.splitStack(Math.min(stack.stackSize, limit)));
        }
        return before - stack.stackSize;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static void say(EntityPlayerMP player, String text) {
        player.addChatMessage(new ChatComponentText("[Auto Dump] " + text));
    }
}
