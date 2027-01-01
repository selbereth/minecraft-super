package dev.mcbridge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.Blocks;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.InventoryLargeChest;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.tileentity.TileEntityChest;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.event.ForgeEventFactory;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;

import cpw.mods.fml.common.eventhandler.Event;

/**
 * Moves stacks from chest slots into other chests, the one thing the server side changes. The stack
 * itself moves, so its data stays as it is. A move happens whole or not at all: the room is counted
 * before anything is taken. Use from the server thread only.
 */
final class ChestMover {
    static final int MAX_MOVES = 54;

    private final EntityPlayerMP player;
    private final World world;
    private final boolean dry;
    private final Map<String, Half> halves = new HashMap<>();
    private final Set<Half> changed = new LinkedHashSet<>();

    private ChestMover(EntityPlayerMP player, World world, boolean dry) {
        this.player = player;
        this.world = world;
        this.dry = dry;
    }

    /** One chest block. On a dry run the slots are copies, so that later moves see the earlier ones. */
    private static final class Half {
        final TileEntityChest tile;
        private final ItemStack[] copies;

        Half(TileEntityChest tile, boolean dry) {
            this.tile = tile;
            copies = dry ? new ItemStack[tile.getSizeInventory()] : null;
            if (!dry) return;
            for (int i = 0; i < copies.length; i++) {
                ItemStack stack = tile.getStackInSlot(i);
                copies[i] = stack == null ? null : stack.copy();
            }
        }

        int size() {
            return tile.getSizeInventory();
        }

        ItemStack get(int slot) {
            return copies != null ? copies[slot] : tile.getStackInSlot(slot);
        }

        void set(int slot, ItemStack stack) {
            if (copies != null) copies[slot] = stack;
            else tile.setInventorySlotContents(slot, stack);
        }
    }

    static JsonObject move(EntityPlayerMP player, JsonObject args) {
        if (!MinecraftServer.getServer().getConfigurationManager().playerEntityList.contains(player)) {
            throw new IllegalArgumentException("you are no longer on the server");
        }
        int dimension = ServerApi.integer(args, "dimension");
        World world = DimensionManager.getWorld(dimension);
        if (world == null) throw new IllegalArgumentException("dimension " + dimension + " is not loaded");
        JsonElement list = json(args, "moves");
        if (list == null || !list.isJsonArray() || list.getAsJsonArray().size() == 0) {
            throw new IllegalArgumentException("moves must be a list");
        }
        JsonArray moves = list.getAsJsonArray();
        if (moves.size() > MAX_MOVES) throw new IllegalArgumentException("at most " + MAX_MOVES + " moves at a time");

        ChestMover mover = new ChestMover(player, world, ServerApi.flag(args, "dry_run"));
        JsonElement from = json(args, "from");
        JsonElement to = json(args, "to");
        JsonArray results = new JsonArray();
        int done = 0;
        try {
            for (int i = 0; i < moves.size(); i++) {
                JsonObject result = new JsonObject();
                result.addProperty("move", i);
                try {
                    if (!moves.get(i).isJsonObject()) throw new IllegalArgumentException("a move must be an object");
                    mover.one(moves.get(i).getAsJsonObject(), from, to, result);
                    result.addProperty("status", mover.dry ? "would_move" : "moved");
                    done++;
                } catch (IllegalArgumentException e) {
                    result.addProperty("status", "refused");
                    result.addProperty("reason", e.getMessage());
                } catch (RuntimeException | LinkageError e) {
                    McBridge.LOGGER.warn("MC Bridge move failed", e);
                    result.addProperty("status", "error");
                    result.addProperty("reason", "server error " + e.getClass().getSimpleName()
                            + ": read both chests before trying again");
                }
                results.add(result);
            }
        } finally {
            for (Half half : mover.changed) half.tile.markDirty();
        }
        JsonObject o = new JsonObject();
        o.addProperty("dimension", dimension);
        o.addProperty("dry_run", mover.dry);
        o.addProperty(mover.dry ? "would_move" : "moved", done);
        o.addProperty("not_moved", moves.size() - done);
        o.add("results", results);
        return o;
    }

    /** An argument that came as JSON text, or null if it was not given. */
    private static JsonElement json(JsonObject args, String name) {
        if (!args.has(name)) return null;
        try {
            return new JsonParser().parse(args.get(name).getAsString());
        } catch (JsonParseException e) {
            throw new IllegalArgumentException(name + " is not valid JSON");
        }
    }

    private void one(JsonObject move, JsonElement defaultFrom, JsonElement defaultTo, JsonObject result) {
        int[] from = position(move.has("from") ? move.get("from") : defaultFrom, "from");
        int[] to = position(move.has("to") ? move.get("to") : defaultTo, "to");
        int slot = number(move, "slot");
        result.add("from", array(from));
        result.addProperty("slot", slot);
        result.add("to", array(to));

        List<Half> source = chest(from);
        List<Half> target = chest(to);
        if (target.contains(source.get(0))) throw new IllegalArgumentException("from and to are the same chest");

        // The slot is numbered within the block at "from", as server_block shows it.
        Half origin = half(from);
        if (slot < 0 || slot >= origin.size()) {
            throw new IllegalArgumentException("slot must be 0 to " + (origin.size() - 1));
        }
        ItemStack stack = origin.get(slot);
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0) {
            throw new IllegalArgumentException("that slot is empty");
        }
        String id = Item.itemRegistry.getNameForObject(stack.getItem());
        if (move.has("id") && !move.get("id").getAsString().equals(id)
                || move.has("damage") && number(move, "damage") != stack.getItemDamage()) {
            throw new IllegalArgumentException(
                    "that slot holds " + id + " with damage " + stack.getItemDamage() + ", not what was asked");
        }
        int count = move.has("count") ? number(move, "count") : stack.stackSize;
        if (count < 1 || count > stack.stackSize) {
            throw new IllegalArgumentException("count must be 1 to " + stack.stackSize);
        }
        int room = room(target, stack);
        if (room < count) {
            throw new IllegalArgumentException("the destination has room for " + room + " of " + count);
        }
        result.addProperty("id", id);
        result.addProperty("damage", stack.getItemDamage());
        result.addProperty("count", count);

        int left = count;
        // Matching stacks first, then empty slots.
        for (Half half : target) {
            for (int i = 0; i < half.size() && left > 0; i++) {
                ItemStack there = half.get(i);
                if (there == null || !same(there, stack)) continue;
                int add = Math.min(left, limit(half, stack) - there.stackSize);
                if (add <= 0) continue;
                there.stackSize += add;
                stack.stackSize -= add;
                left -= add;
                changed(half);
            }
        }
        boolean wentWhole = false;
        for (Half half : target) {
            for (int i = 0; i < half.size() && left > 0; i++) {
                if (half.get(i) != null) continue;
                int add = Math.min(left, limit(half, stack));
                if (add == stack.stackSize) {
                    // All that is left: the very same stack goes over.
                    origin.set(slot, null);
                    half.set(i, stack);
                    wentWhole = true;
                } else {
                    half.set(i, stack.splitStack(add));
                }
                left -= add;
                changed(half);
            }
        }
        // Merged away to nothing.
        if (!wentWhole && stack.stackSize <= 0) origin.set(slot, null);
        changed(origin);
        if (!dry) {
            McBridge.LOGGER.info("MC Bridge: {} moved {} x {}:{} from {},{},{} slot {} to {},{},{} in dimension {}",
                    player.getCommandSenderName(), count, id, stack.getItemDamage(), from[0], from[1], from[2], slot,
                    to[0], to[1], to[2], world.provider.dimensionId);
        }
    }

    private void changed(Half half) {
        if (!dry) changed.add(half);
    }

    private static boolean same(ItemStack a, ItemStack b) {
        return a.isItemEqual(b) && ItemStack.areItemStackTagsEqual(a, b);
    }

    private static int limit(Half half, ItemStack stack) {
        return Math.min(stack.getMaxStackSize(), half.tile.getInventoryStackLimit());
    }

    private static int room(List<Half> target, ItemStack stack) {
        int room = 0;
        for (Half half : target) {
            for (int i = 0; i < half.size(); i++) {
                ItemStack there = half.get(i);
                if (there == null) room += limit(half, stack);
                else if (same(there, stack)) room += Math.max(0, limit(half, stack) - there.stackSize);
            }
        }
        return room;
    }

    /**
     * The chest at a position, both halves if it is double, in the order the game shows them. Refuses
     * if it is not a chest, not loaded, protected from this player or open.
     */
    private List<Half> chest(int[] at) {
        int x = at[0], y = at[1], z = at[2];
        Block block = loadedBlock(x, y, z);
        if (block != Blocks.chest && block != Blocks.trapped_chest) {
            throw new IllegalArgumentException("no vanilla or trapped chest at " + x + "," + y + "," + z);
        }
        List<int[]> positions = new ArrayList<>();
        positions.add(at);
        int[][] sides = {{-1, 0}, {1, 0}, {0, -1}, {0, 1}};
        for (int[] side : sides) {
            // Looking into an unloaded chunk would load it, and the other half could be there.
            if (loadedBlock(x + side[0], y, z + side[1]) != block) continue;
            // The half with the lower coordinate comes first.
            positions.add(side[0] + side[1] < 0 ? 0 : positions.size(), new int[] {x + side[0], y, z + side[1]});
        }
        if (positions.size() > 2) throw new IllegalArgumentException("more than two chests touch there");
        List<Half> found = new ArrayList<>();
        for (int[] p : positions) found.add(half(p));
        for (int[] p : positions) {
            if (!mayOpen(p[0], p[1], p[2])) {
                throw new IllegalArgumentException("the chest at " + x + "," + y + "," + z + " is protected");
            }
        }
        if (isOpen(found)) {
            throw new IllegalArgumentException("the chest at " + x + "," + y + "," + z + " is open; close it first");
        }
        return found;
    }

    private Block loadedBlock(int x, int y, int z) {
        if (y < 0 || y > 255) throw new IllegalArgumentException("y must be 0 to 255");
        if (!world.blockExists(x, y, z)) throw new IllegalArgumentException("that chunk is not loaded");
        return world.getBlock(x, y, z);
    }

    private Half half(int[] p) {
        String key = p[0] + "," + p[1] + "," + p[2];
        Half half = halves.get(key);
        if (half == null) {
            TileEntity tile = world.getTileEntity(p[0], p[1], p[2]);
            if (tile == null || tile.getClass() != TileEntityChest.class) {
                throw new IllegalArgumentException("no plain chest at " + key);
            }
            half = new Half((TileEntityChest) tile, dry);
            halves.put(key, half);
        }
        return half;
    }

    /** Any player's open window that shows a slot of this chest, or a lid that says it is in use. */
    private static boolean isOpen(List<Half> chest) {
        for (Half half : chest) {
            if (half.tile.numPlayersUsing > 0) return true;
        }
        for (Object online : MinecraftServer.getServer().getConfigurationManager().playerEntityList) {
            EntityPlayer other = (EntityPlayer) online;
            if (other.openContainer == null) continue;
            for (Object object : other.openContainer.inventorySlots) {
                IInventory shown = ((Slot) object).inventory;
                for (Half half : chest) {
                    if (shown == half.tile || shown instanceof InventoryLargeChest
                            && ((InventoryLargeChest) shown).isPartOfLargeChest(half.tile)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Asks what a right-click would: spawn protection, then claims and other mods through the Forge event. */
    private boolean mayOpen(int x, int y, int z) {
        if (MinecraftServer.getServer().isBlockProtected(world, x, y, z, player)) return false;
        PlayerInteractEvent event = ForgeEventFactory.onPlayerInteract(
                player, PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK, x, y, z, 1, world);
        return !event.isCanceled() && event.useBlock != Event.Result.DENY;
    }

    private static int[] position(JsonElement value, String name) {
        if (value == null || !value.isJsonArray() || value.getAsJsonArray().size() != 3) {
            throw new IllegalArgumentException(name + " must be [x, y, z]");
        }
        int[] p = new int[3];
        for (int i = 0; i < 3; i++) p[i] = whole(value.getAsJsonArray().get(i), name);
        if (Math.abs((long) p[0]) > 30_000_000 || Math.abs((long) p[2]) > 30_000_000) {
            throw new IllegalArgumentException(name + " is outside the world");
        }
        return p;
    }

    private static int number(JsonObject o, String name) {
        if (!o.has(name)) throw new IllegalArgumentException("missing " + name);
        return whole(o.get(name), name);
    }

    private static int whole(JsonElement value, String name) {
        try {
            return Integer.parseInt(value.getAsString().trim());
        } catch (NumberFormatException | UnsupportedOperationException | IllegalStateException e) {
            throw new IllegalArgumentException(name + " must be a whole number");
        }
    }

    private static JsonArray array(int[] p) {
        JsonArray a = new JsonArray();
        for (int value : p) a.add(new JsonPrimitive(value));
        return a;
    }
}
