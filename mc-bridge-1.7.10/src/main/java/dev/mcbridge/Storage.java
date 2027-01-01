package dev.mcbridge;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.inventory.IInventory;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.tileentity.TileEntity;

/**
 * What one block holds. Big storage shows at most a stack per slot through IInventory, so the mods' own
 * stored counts are read instead, by reflection. Only plain getters are used: nothing is synced, marked
 * dirty or written to. Use from the server thread only.
 */
final class Storage {
    private static final String SD = "com.jaquadro.minecraft.storagedrawers.";
    private static final String BARREL = "mcp.mobius.betterbarrels.common.blocks.";
    private static final String DEEP = "powercrystals.minefactoryreloaded.api.IDeepStorageUnit";

    static final class Entry {
        int slot = -1;
        String id;
        int damage;
        String name;
        long count;
        boolean fromCell;
        ItemStack stack;
    }

    final List<Entry> items = new ArrayList<>();
    final List<String> warnings = new ArrayList<>();
    int slots;
    int slotsUsed;
    /** It only shows other blocks' contents, which are counted where they are. */
    boolean proxy;

    /** Stacks and shared stores already counted, by identity. One set for a whole scan. */
    private final Set<Object> seen;

    private Storage(Set<Object> seen) {
        this.seen = seen;
    }

    /** True if this block can hold items at all. */
    static boolean holdsItems(TileEntity tile) {
        return tile instanceof IInventory;
    }

    static Storage read(TileEntity tile, Set<Object> seen) {
        Storage s = new Storage(seen);
        try {
            if (is(tile, SD + "block.tile.TileEntityController") || is(tile, SD + "block.tile.TileEntitySlave")) {
                s.proxy = true;
            } else if (is(tile, SD + "block.tile.TileEntityDrawers")) {
                s.drawers(tile);
            } else if (is(tile, BARREL + "TileEntityBarrel")) {
                s.barrel(tile);
            } else {
                Object machine = is(tile, "gregtech.api.metatileentity.BaseMetaTileEntity")
                        ? call(tile, "getMetaTileEntity") : null;
                if (machine != null && is(machine, "gregtech.common.tileentities.storage.MTEDigitalChestBase")) {
                    s.digitalChest((IInventory) tile, machine);
                } else if (is(tile, DEEP)) {
                    s.deepStorage(tile);
                } else {
                    s.plain((IInventory) tile);
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            // A mod's own code failed, or is not what this was written for.
            Throwable cause = e instanceof InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            s.warnings.add("could not be read fully (" + cause.getClass().getSimpleName() + "): counts are incomplete");
        }
        return s;
    }

    private void plain(IInventory inventory) {
        slots = inventory.getSizeInventory();
        for (int slot = 0; slot < slots; slot++) slot(inventory, slot);
    }

    private void slot(IInventory inventory, int slot) {
        ItemStack stack = inventory.getStackInSlot(slot);
        // Parts of one multiblock hand out the very same stacks: count them once.
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0 || !seen.add(stack)) return;
        slotsUsed++;
        add(slot, stack, stack.stackSize);
    }

    private void drawers(TileEntity tile) throws ReflectiveOperationException {
        Class<?> group = type(SD + "api.storage.IDrawerGroup");
        Class<?> drawerType = type(SD + "api.storage.IDrawer");
        Class<?> fractional = type(SD + "api.storage.IFractionalDrawer");
        boolean vending = (Boolean) call(tile, "isVending");
        slots = (Integer) group.getMethod("getDrawerCount").invoke(tile);
        for (int slot = 0; slot < slots; slot++) {
            Object drawer = group.getMethod("getDrawer", int.class).invoke(tile, slot);
            if (drawer == null) continue;
            ItemStack stack = (ItemStack) drawerType.getMethod("getStoredItemPrototype").invoke(drawer);
            if (stack == null || stack.getItem() == null) continue;
            long count;
            if (vending) {
                warnings.add("vending drawer: supply is unlimited, count is not meaningful");
                count = 0;
            } else if (fractional.isInstance(drawer)) {
                // A compacting drawer shows one pile as ingots, blocks and nuggets. The remainder is what
                // each size adds to the larger ones, so that the rows add up to the pile.
                count = (Integer) fractional.getMethod("getStoredItemRemainder").invoke(drawer);
            } else {
                count = (Integer) drawerType.getMethod("getStoredItemCount").invoke(drawer);
            }
            if (count <= 0 && !vending) continue;
            slotsUsed++;
            add(slot, stack, count);
        }
    }

    private void barrel(TileEntity tile) throws ReflectiveOperationException {
        Class<?> type = type(BARREL + "IBarrelStorage");
        Object store = call(tile, "getStorage");
        slots = 1;
        // Linked ender barrels share one store.
        if (store == null || !seen.add(store)) return;
        ItemStack stack = (ItemStack) type.getMethod("getItem").invoke(store);
        if (stack == null || stack.getItem() == null) return;
        long count = (Integer) type.getMethod("getAmount").invoke(store);
        if ((Boolean) type.getMethod("isCreative").invoke(store)) {
            warnings.add("creative barrel: supply is unlimited, count is not meaningful");
        }
        if (count <= 0) return;
        slotsUsed = 1;
        add(0, stack, count);
    }

    /** GregTech Super and Quantum Chests: a stored count, an input slot, an output slot and a display slot. */
    private void digitalChest(IInventory tile, Object machine) throws ReflectiveOperationException {
        ItemStack stored = (ItemStack) call(machine, "getItemStack");
        long count = (Integer) call(machine, "getItemCount");
        slots = 3;
        if (stored != null && stored.getItem() != null && count > 0) {
            slotsUsed++;
            add(-1, stored, count);
        }
        slot(tile, 0);
        slot(tile, 1); // slot 2 only displays what is stored
    }

    private void deepStorage(TileEntity tile) throws ReflectiveOperationException {
        ItemStack stack = (ItemStack) type(DEEP).getMethod("getStoredItemType").invoke(tile);
        slots = 1;
        warnings.add("deep storage: only its stored item and count are listed");
        if (stack == null || stack.getItem() == null || stack.stackSize <= 0) return;
        slotsUsed = 1;
        add(0, stack, stack.stackSize);
    }

    private void add(int slot, ItemStack stack, long count) {
        Entry entry = entry(stack, count);
        entry.slot = slot;
        items.add(entry);
        cell(stack, Math.max(1, count));
    }

    private static Entry entry(ItemStack stack, long count) {
        Entry entry = new Entry();
        entry.stack = stack;
        entry.id = Item.itemRegistry.getNameForObject(stack.getItem());
        entry.damage = stack.getItemDamage();
        entry.count = count;
        try {
            entry.name = stack.getDisplayName();
        } catch (RuntimeException | LinkageError e) {
            entry.name = null; // some mods can only name items on a client
        }
        return entry;
    }

    /** If the stack is an AE2 storage cell, as in a drive, also lists the items in it. */
    private void cell(ItemStack stack, long cells) {
        try {
            Class<?> api = Class.forName("appeng.api.AEApi");
            Object ae = api.getMethod("instance").invoke(null);
            Class<?> apiType = type("appeng.api.IAppEngApi");
            Object registries = apiType.getMethod("registries").invoke(ae);
            Object registry = type("appeng.api.features.IRegistryContainer").getMethod("cell").invoke(registries);
            Class<?> registryType = type("appeng.api.storage.ICellRegistry");
            if (!(Boolean) registryType.getMethod("isCellHandled", ItemStack.class).invoke(registry, stack)) return;

            Class<?> channel = type("appeng.api.storage.StorageChannel");
            // A copy, so that opening the cell cannot change the stored one.
            Object inventory = registryType
                    .getMethod("getCellInventory", ItemStack.class, type("appeng.api.storage.ISaveProvider"), channel)
                    .invoke(registry, stack.copy(), null, channel.getField("ITEMS").get(null));
            if (inventory == null) return; // a fluid or essentia cell
            if (stack.getItem().getClass().getName().contains("Creative")) {
                warnings.add("creative storage cell: its counts are not real stock");
            }
            Object storage = apiType.getMethod("storage").invoke(ae);
            Object list = type("appeng.api.storage.IStorageHelper").getMethod("createItemList").invoke(storage);
            type("appeng.api.storage.IMEInventory")
                    .getMethod("getAvailableItems", type("appeng.api.storage.data.IItemList"))
                    .invoke(inventory, list);
            Method asStack = type("appeng.api.storage.data.IAEItemStack").getMethod("getItemStack");
            Method size = type("appeng.api.storage.data.IAEStack").getMethod("getStackSize");
            for (Object stored : (Iterable<?>) list) {
                long count = (Long) size.invoke(stored);
                ItemStack item = (ItemStack) asStack.invoke(stored);
                if (count <= 0 || item == null || item.getItem() == null) continue;
                Entry entry = entry(item, count * cells);
                entry.fromCell = true;
                items.add(entry);
            }
        } catch (ClassNotFoundException e) {
            // no AE2
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnings.add("a storage cell could not be read: its contents are not counted");
        }
    }

    /** Whether the object is of the named class or interface; false if its mod is not installed. */
    private static boolean is(Object object, String name) {
        try {
            return type(name).isInstance(object);
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, Storage.class.getClassLoader());
    }

    /** Calls a mod's public method that takes nothing. */
    private static Object call(Object object, String method) throws ReflectiveOperationException {
        return object.getClass().getMethod(method).invoke(object);
    }
}
