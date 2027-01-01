package dev.mcbridge;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.PlayerEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.DimensionManager;
import net.minecraftforge.common.config.Configuration;

/**
 * What the server answers. Only "move" (see {@link ChestMover}) changes the world, and only for ops.
 * Nothing loads a chunk or runs a command. By default only ops are answered. Everything runs on the
 * server thread.
 */
public final class ServerApi {
    static final int MAX_REGION_VOLUME = 262_144;
    /** About how much of a list one reply holds; the rest is asked for with offset. */
    private static final int PAGE_CHARS = 40_000;
    private static final int MAX_BLOCK_ITEMS = 300;
    private static final int MAX_WARNINGS = 40;
    private static final int MAX_DATA_CHARS = 60_000;
    private static final int MAX_DATA_OFFSET = 1_000_000;
    private static final int NBT_CAP = 2000;
    private static final int REQUESTS_PER_TICK = 2;
    private static final int REQUESTS_PER_PLAYER = 4;
    private static final long TICK_BUDGET_NANOS = 20_000_000L;
    /** Waiting requests of each player, in the order the players are served. Guarded by itself. */
    private static final Map<UUID, ArrayDeque<Object[]>> REQUESTS = new LinkedHashMap<>();

    private final File configFile;
    private static volatile boolean settingsStale = true;
    private static volatile boolean enabled = true;
    private static volatile boolean allowNonOps;
    private static volatile boolean moveItems = true;
    private static volatile int opLevel = 2;

    ServerApi(File configFile) {
        this.configFile = configFile;
    }

    /** Reads the server settings, from the same file the client half uses for its own. */
    private void loadSettings() {
        Configuration config = new Configuration(configFile);
        enabled = config.getBoolean("enabled", "server", true, "Server only: answer MC Bridge requests at all.");
        allowNonOps = config.getBoolean("allowNonOps", "server", false,
                "Server only: also answer players who are not op. They could then read any loaded block and chest.");
        moveItems = config.getBoolean("moveItems", "server", true,
                "Server only: let ops move stacks between chests with the move_items tool.");
        opLevel = config.getInt("opLevel", "server", 2, 1, 4, "Server only: permission level that counts as op.");
        if (config.hasChanged()) config.save();
    }

    /** Called on the network thread. False if this player already has too many requests waiting. */
    static boolean queue(EntityPlayerMP player, Net.Request request) {
        synchronized (REQUESTS) {
            ArrayDeque<Object[]> own = REQUESTS.computeIfAbsent(player.getUniqueID(), id -> new ArrayDeque<>());
            if (own.size() >= REQUESTS_PER_PLAYER) return false;
            own.add(new Object[] {player, request});
            return true;
        }
    }

    /** The oldest request of the player whose turn it is, who then goes to the back of the line. */
    private static Object[] nextRequest() {
        synchronized (REQUESTS) {
            Iterator<Map.Entry<UUID, ArrayDeque<Object[]>>> players = REQUESTS.entrySet().iterator();
            if (!players.hasNext()) return null;
            Map.Entry<UUID, ArrayDeque<Object[]>> first = players.next();
            players.remove();
            Object[] request = first.getValue().poll();
            if (!first.getValue().isEmpty()) REQUESTS.put(first.getKey(), first.getValue());
            return request;
        }
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.player instanceof EntityPlayerMP)) return;
        // So that an edited setting applies at the next join. This runs off the server thread.
        settingsStale = true;
        Net.CHANNEL.sendTo(new Net.Hello(), (EntityPlayerMP) event.player);
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (settingsStale) {
            settingsStale = false;
            loadSettings();
        }
        long started = System.nanoTime();
        for (int i = 0; i < REQUESTS_PER_TICK && System.nanoTime() - started < TICK_BUDGET_NANOS; i++) {
            Object[] next = nextRequest();
            if (next == null) return;
            EntityPlayerMP player = (EntityPlayerMP) next[0];
            Net.Request request = (Net.Request) next[1];
            Net.CHANNEL.sendTo(new Net.Reply(request.id, answer(player, request)), player);
        }
    }

    private static String answer(EntityPlayerMP player, Net.Request request) {
        JsonObject out;
        try {
            boolean isOp = player.canCommandSenderUseCommand(opLevel, "mcbridge");
            JsonObject args = new JsonParser().parse(request.args).getAsJsonObject();
            if (request.op.equals("status")) {
                out = new JsonObject();
                out.addProperty("server_version", McBridge.VERSION);
                out.addProperty("enabled", enabled);
                out.addProperty("you_are_op", isOp);
                out.addProperty("you_may_read", enabled && (isOp || allowNonOps));
                out.addProperty("you_may_move", enabled && moveItems && isOp);
            } else if (request.op.equals("move")) {
                if (!enabled) throw new IllegalArgumentException("MC Bridge is switched off on this server");
                if (!moveItems) {
                    throw new IllegalArgumentException("moving items is switched off on this server "
                            + "(moveItems in the server's config/mcbridge.cfg)");
                }
                // allowNonOps is about reading. Moving is always for ops only.
                if (!isOp) throw new IllegalArgumentException("only ops may move items through MC Bridge");
                if (!args.has("dimension")) args.addProperty("dimension", player.dimension);
                out = ChestMover.move(player, args);
            } else {
                if (!enabled) throw new IllegalArgumentException("MC Bridge is switched off on this server");
                if (!isOp && !allowNonOps) {
                    throw new IllegalArgumentException("only ops may read through MC Bridge on this server "
                            + "(allowNonOps in the server's config/mcbridge.cfg)");
                }
                if (!args.has("dimension")) args.addProperty("dimension", player.dimension);
                out = read(request.op, args);
            }
            out.addProperty("ok", true);
        } catch (IllegalArgumentException e) {
            out = error(e.getMessage());
        } catch (Throwable t) {
            McBridge.LOGGER.warn("MC Bridge server request failed", t);
            out = error("server error: " + t.getClass().getSimpleName());
        }
        String json = out.toString();
        if (json.getBytes(StandardCharsets.UTF_8).length > Net.MAX_REPLY_BYTES) {
            json = error("reply too large: use a smaller box").toString();
        }
        return json;
    }

    static JsonObject error(String message) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", message == null ? "error" : message);
        return o;
    }

    static JsonObject read(String op, JsonObject args) {
        int dimension = integer(args, "dimension");
        World world = DimensionManager.getWorld(dimension);
        if (world == null) throw new IllegalArgumentException("dimension " + dimension + " is not loaded");
        if (op.equals("block")) return block(world, args);
        if (op.equals("region")) return region(world, args);
        throw new IllegalArgumentException("unknown operation");
    }

    private static JsonObject block(World world, JsonObject args) {
        int x = integer(args, "x");
        int y = integer(args, "y");
        int z = integer(args, "z");
        if (y < 0 || y > 255) throw new IllegalArgumentException("y must be 0 to 255");
        // Asking about an unloaded block would load its chunk.
        if (!world.blockExists(x, y, z)) throw new IllegalArgumentException("that chunk is not loaded");

        Block block = world.getBlock(x, y, z);
        JsonObject o = new JsonObject();
        o.addProperty("dimension", world.provider.dimensionId);
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        o.addProperty("id", Block.blockRegistry.getNameForObject(block));
        o.addProperty("metadata", world.getBlockMetadata(x, y, z));
        TileEntity tile = world.getTileEntity(x, y, z);
        if (tile == null) return o;

        o.addProperty("block_entity", tile.getClass().getName());
        if (Storage.holdsItems(tile)) {
            Storage storage = Storage.read(tile, newSet());
            if (storage.proxy) {
                o.addProperty("note", "shows the drawers connected to it; ask for the drawers themselves");
            } else {
                describe(o, storage, MAX_BLOCK_ITEMS);
            }
        }
        try {
            NBTTagCompound tag = new NBTTagCompound();
            tile.writeToNBT(tag);
            int offset = args.has("offset") ? integer(args, "offset") : 0;
            if (offset < 0 || offset > MAX_DATA_OFFSET) throw new IllegalArgumentException("offset is out of range");
            String data = NbtText.write(tag, offset + MAX_DATA_CHARS);
            if (offset > data.length()) throw new IllegalArgumentException("offset is out of range");
            int end = Math.min(data.length(), offset + MAX_DATA_CHARS);
            o.addProperty("data_offset", offset);
            o.addProperty("data", data.substring(offset, end));
            if (end < data.length()) o.addProperty("data_next_offset", end);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (RuntimeException | LinkageError e) {
            o.addProperty("data_error", e.getClass().getSimpleName());
        }
        return o;
    }

    private static Set<Object> newSet() {
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    /** One block's storage, slot by slot. */
    private static void describe(JsonObject o, Storage storage, int maxItems) {
        JsonArray items = new JsonArray();
        int omitted = 0;
        for (Storage.Entry entry : storage.items) {
            if (items.size() >= maxItems) {
                omitted++;
                continue;
            }
            JsonObject item = item(entry, entry.count);
            if (entry.slot >= 0) item.addProperty("slot", entry.slot);
            if (entry.fromCell) item.addProperty("in_cell", true);
            if (!entry.fromCell && entry.stack.hasTagCompound()) {
                String nbt = NbtText.write(entry.stack.getTagCompound(), NBT_CAP);
                item.addProperty("nbt", nbt.length() <= NBT_CAP ? nbt : nbt.substring(0, NBT_CAP) + "...(cut)");
            }
            items.add(item);
        }
        o.addProperty("slots", storage.slots);
        o.addProperty("slots_used", storage.slotsUsed);
        o.add("items", items);
        if (omitted > 0) {
            o.addProperty("items_omitted", omitted);
            o.addProperty("items_note", "scan a box of just this block with contents=true for all totals");
        }
        if (!storage.warnings.isEmpty()) o.addProperty("warning", String.join("; ", storage.warnings));
    }

    private static JsonObject item(Storage.Entry entry, long count) {
        JsonObject o = new JsonObject();
        o.addProperty("id", entry.id);
        o.addProperty("damage", entry.damage);
        o.addProperty("count", count);
        if (entry.name != null) o.addProperty("name", entry.name);
        return o;
    }

    /** One page of a list: entries from offset on, until the reply is big enough. */
    private static final class Page {
        final JsonArray entries = new JsonArray();
        final int offset;
        int total;
        private int chars;
        private boolean full;

        Page(int offset) {
            this.offset = offset;
        }

        /** Counts one more entry of the list; true if it belongs on this page. */
        boolean wants() {
            return total++ >= offset && !full;
        }

        void add(JsonObject entry) {
            int length = entry.toString().length();
            if (entries.size() > 0 && chars + length > PAGE_CHARS) {
                full = true;
                return;
            }
            entries.add(entry);
            chars += length;
        }

        void addTo(JsonObject o, String name) {
            o.add(name, entries);
            o.addProperty(name + "_total", total);
            o.addProperty("offset", offset);
            if (offset + entries.size() < total) o.addProperty("next_offset", offset + entries.size());
        }
    }

    static boolean flag(JsonObject args, String name) {
        return args.has(name) && "true".equalsIgnoreCase(args.get(name).getAsString());
    }

    private static JsonObject region(World world, JsonObject args) {
        int x1 = integer(args, "x1"), y1 = integer(args, "y1"), z1 = integer(args, "z1");
        int x2 = integer(args, "x2"), y2 = integer(args, "y2"), z2 = integer(args, "z2");
        int minX = Math.min(x1, x2), maxX = Math.max(x1, x2);
        int minY = Math.max(0, Math.min(y1, y2)), maxY = Math.min(255, Math.max(y1, y2));
        int minZ = Math.min(z1, z2), maxZ = Math.max(z1, z2);
        // In long, and side by side first, so that huge numbers cannot overflow past the check.
        long dx = (long) maxX - minX + 1, dy = (long) maxY - minY + 1, dz = (long) maxZ - minZ + 1;
        if (dy < 1) throw new IllegalArgumentException("the box is outside y 0 to 255");
        if (dx > MAX_REGION_VOLUME || dz > MAX_REGION_VOLUME || dx * dy * dz > MAX_REGION_VOLUME
                || Math.abs((long) minX) > 30_000_000 || Math.abs((long) minZ) > 30_000_000) {
            throw new IllegalArgumentException("region too large: max " + MAX_REGION_VOLUME + " blocks");
        }
        boolean contents = flag(args, "contents");
        boolean each = contents && flag(args, "per_inventory");
        int offset = args.has("offset") ? integer(args, "offset") : 0;
        if (offset < 0) throw new IllegalArgumentException("offset is out of range");

        Map<String, Integer> counts = new TreeMap<>();
        Map<String, Storage.Entry> totals = new TreeMap<>();
        Map<String, Long> sums = new TreeMap<>();
        Page page = new Page(offset);
        JsonArray warnings = new JsonArray();
        Set<Object> seen = newSet(); // for the whole box, so that shared storage counts once
        int warned = 0, inventories = 0, proxies = 0, unloaded = 0;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (!world.blockExists(x, minY, z)) {
                    unloaded += (int) dy;
                    continue;
                }
                for (int y = minY; y <= maxY; y++) {
                    Block block = world.getBlock(x, y, z);
                    if (block.isAir(world, x, y, z)) continue;
                    if (!contents) counts.merge(Block.blockRegistry.getNameForObject(block), 1, Integer::sum);
                    if (!block.hasTileEntity(world.getBlockMetadata(x, y, z))) continue;
                    TileEntity tile = world.getTileEntity(x, y, z);
                    if (tile == null || contents && !Storage.holdsItems(tile)) continue;
                    if (!contents) {
                        if (page.wants()) page.add(position(block, x, y, z));
                        continue;
                    }
                    Storage storage = Storage.read(tile, seen);
                    if (storage.proxy) {
                        proxies++;
                        continue;
                    }
                    if (storage.slots == 0 && storage.warnings.isEmpty()) continue;
                    inventories++;
                    if (!storage.warnings.isEmpty() && warned++ < MAX_WARNINGS) {
                        JsonObject warning = position(block, x, y, z);
                        warning.addProperty("warning", String.join("; ", storage.warnings));
                        warnings.add(warning);
                    }
                    if (each) {
                        if (page.wants()) {
                            JsonObject entity = position(block, x, y, z);
                            describe(entity, storage, MAX_BLOCK_ITEMS);
                            page.add(entity);
                        }
                        continue;
                    }
                    for (Storage.Entry entry : storage.items) {
                        String key = entry.id + "|" + entry.damage + "|" + entry.name;
                        totals.putIfAbsent(key, entry);
                        sums.merge(key, entry.count, Long::sum);
                    }
                }
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("dimension", world.provider.dimensionId);
        if (contents) {
            if (!each) {
                totals.forEach((key, entry) -> {
                    if (page.wants()) page.add(item(entry, sums.get(key)));
                });
            }
            o.addProperty("inventories_read", inventories);
            if (proxies > 0) o.addProperty("drawer_controllers_and_slaves_skipped", proxies);
            o.addProperty("warnings_total", warned);
            o.add("warnings", warnings);
            page.addTo(o, each ? "inventories" : "items");
        } else {
            JsonObject blocks = new JsonObject();
            counts.forEach(blocks::addProperty);
            o.add("block_counts", blocks);
            page.addTo(o, "block_entities");
        }
        o.addProperty("unloaded_blocks_skipped", unloaded);
        return o;
    }

    private static JsonObject position(Block block, int x, int y, int z) {
        JsonObject o = new JsonObject();
        o.addProperty("id", Block.blockRegistry.getNameForObject(block));
        o.addProperty("x", x);
        o.addProperty("y", y);
        o.addProperty("z", z);
        return o;
    }

    static int integer(JsonObject args, String name) {
        if (!args.has(name)) throw new IllegalArgumentException("missing " + name);
        try {
            return Integer.parseInt(args.get(name).getAsString().trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be a whole number");
        }
    }
}
