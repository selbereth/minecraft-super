package dev.autodump;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedList;
import java.util.List;

import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityClientPlayerMP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.IInventory;
import net.minecraft.inventory.Slot;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C08PacketPlayerBlockPlacement;
import net.minecraft.network.play.client.C09PacketHeldItemChange;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;

import org.lwjgl.input.Keyboard;

import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.InputEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;

/** Opens the nearby chests one at a time and shift-clicks matching items into each. */
public class Dumper {

    /** The server refuses to open a block whose centre is this far (squared) from the player. */
    private static final double REACH_SQ = 64.0;
    private static final int OPEN_TIMEOUT = 30;
    private static final int SETTLE = 4;
    private static final int PAUSE = 2;

    private final KeyBinding key = new KeyBinding("Dump into nearby chests", Keyboard.KEY_NONE, "Auto Dump");
    private final File configFile;
    private final LinkedList<int[]> queue = new LinkedList<int[]>();

    private Settings settings;
    private EntityClientPlayerMP player;
    private boolean running;
    private boolean waiting;
    private int ticks;
    private int openTicks;
    private int moved;
    private int skipped;
    private int previousSlot;

    Dumper(File configFile) {
        this.configFile = configFile;
        settings = new Settings(configFile); // writes the file on first start
        ClientRegistry.registerKeyBinding(key);
    }

    @SubscribeEvent
    public void onKey(InputEvent.KeyInputEvent event) {
        if (key.isPressed() || ctrlShortcut()) start();
    }

    /** Ctrl plus the configured key. Ctrl+Q would also throw the held stack, so that press is used up here. */
    private boolean ctrlShortcut() {
        Minecraft mc = Minecraft.getMinecraft();
        int pressed = Keyboard.getEventKey();
        if (mc.currentScreen != null || settings.ctrlKey == Keyboard.KEY_NONE || pressed != settings.ctrlKey
            || !Keyboard.getEventKeyState() || !GuiScreen.isCtrlKeyDown()) return false;
        KeyBinding drop = mc.gameSettings.keyBindDrop;
        if (drop.getKeyCode() == pressed) {
            while (drop.isPressed()) {
                // drained before the game acts on it
            }
        }
        return true;
    }

    @SubscribeEvent
    public void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Net.serverHasMod = false;
    }

    @SubscribeEvent
    public void onMouse(InputEvent.MouseInputEvent event) {
        if (key.isPressed()) start();
    }

    private void start() {
        Minecraft mc = Minecraft.getMinecraft();
        if (running || mc.thePlayer == null || mc.currentScreen != null) return;
        player = mc.thePlayer;
        if (Net.serverHasMod) { // the server does the moving, and reaches farther
            Net.CHANNEL.sendToServer(new Net.Request(new Settings(configFile)));
            return;
        }
        if (player.isSneaking()) {
            say("Stop sneaking first.");
            return;
        }
        if (player.inventory.getItemStack() != null) return;
        settings = new Settings(configFile);
        queue.clear();
        int tooFar = findChests(mc);
        if (tooFar > 0) say(tooFar + " chest(s) in range are too far away to open.");
        if (queue.isEmpty()) {
            say("No chests to open.");
            return;
        }
        // An empty hand stops a held tool (a wrench, say) from acting on the chest.
        previousSlot = player.inventory.currentItem;
        for (int i = 0; i < 9; i++) {
            if (player.inventory.mainInventory[i] == null) {
                select(i);
                break;
            }
        }
        running = true;
        waiting = false;
        ticks = 0;
        moved = 0;
        skipped = 0;
    }

    /** Fills the queue, nearest first, and returns how many chests in range are out of reach. */
    private int findChests(Minecraft mc) {
        int tooFar = 0;
        for (Object object : new ArrayList<Object>(mc.theWorld.loadedTileEntityList)) {
            TileEntity tile = (TileEntity) object;
            if (!(tile instanceof IInventory) || !tile.getClass().getSimpleName().contains("Chest")) continue;
            int dx = Math.abs(tile.xCoord - floor(player.posX));
            int dy = Math.abs(tile.yCoord - floor(player.boundingBox.minY));
            int dz = Math.abs(tile.zCoord - floor(player.posZ));
            if (Math.max(dx, Math.max(dy, dz)) > settings.range) continue;
            int[] pos = { tile.xCoord, tile.yCoord, tile.zCoord };
            if (distanceSq(pos) >= REACH_SQ) tooFar++;
            else queue.add(pos);
        }
        Collections.sort(queue, new Comparator<int[]>() {

            @Override
            public int compare(int[] a, int[] b) {
                return Double.compare(distanceSq(a), distanceSq(b));
            }
        });
        return tooFar;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private double distanceSq(int[] pos) {
        return player.getDistanceSq(pos[0] + 0.5, pos[1] + 0.5, pos[2] + 0.5);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (!running || event.phase != TickEvent.Phase.END) return;
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer != player) { // died, changed world or disconnected
            running = false;
            return;
        }
        ticks++;
        if (waiting) {
            if (player.openContainer != player.inventoryContainer) {
                if (++openTicks < SETTLE) return; // let the contents arrive
                transfer(mc, player.openContainer);
                player.closeScreen();
                next();
            } else if (ticks > OPEN_TIMEOUT) {
                skipped++;
                next();
            }
        } else if (ticks >= PAUSE) {
            if (mc.currentScreen != null) finish("Stopped: another screen is open.");
            else if (queue.isEmpty()) finish(null);
            else open(mc, queue.removeFirst());
        }
    }

    private void next() {
        waiting = false;
        ticks = 0;
    }

    private void open(Minecraft mc, int[] pos) {
        if (distanceSq(pos) >= REACH_SQ) {
            skipped++;
            return;
        }
        waiting = true;
        ticks = 0;
        openTicks = 0;
        player.sendQueue.addToSendQueue(new C08PacketPlayerBlockPlacement(
            pos[0], pos[1], pos[2], 1, player.inventory.getCurrentItem(), 0.5F, 1.0F, 0.5F));
        dropOtherHalf(mc, pos);
    }

    /** A double chest is one inventory, so it is opened once. */
    private void dropOtherHalf(Minecraft mc, int[] pos) {
        Block block = mc.theWorld.getBlock(pos[0], pos[1], pos[2]);
        if (block != net.minecraft.init.Blocks.chest && block != net.minecraft.init.Blocks.trapped_chest) return;
        for (int i = queue.size() - 1; i >= 0; i--) {
            int[] other = queue.get(i);
            if (other[1] == pos[1] && Math.abs(other[0] - pos[0]) + Math.abs(other[2] - pos[2]) == 1
                && mc.theWorld.getBlock(other[0], other[1], other[2]) == block) {
                queue.remove(i);
            }
        }
    }

    private void transfer(Minecraft mc, Container container) {
        List<ItemStack> stored = new ArrayList<ItemStack>();
        List<Slot> mine = new ArrayList<Slot>();
        for (Object object : container.inventorySlots) {
            Slot slot = (Slot) object;
            if (slot.inventory == player.inventory) mine.add(slot);
            else if (slot.getHasStack()) stored.add(slot.getStack().copy());
        }
        for (Slot slot : mine) {
            ItemStack stack = slot.getStack();
            if (stack == null || settings.keeps(stack)) continue;
            if (!settings.includeHotbar && slot.getSlotIndex() < 9) continue;
            for (ItemStack other : stored) {
                if (!settings.matches(stack, other)) continue;
                int before = stack.stackSize;
                mc.playerController.windowClick(container.windowId, slot.slotNumber, 0, 1, player);
                moved += before - (slot.getHasStack() ? slot.getStack().stackSize : 0);
                break;
            }
        }
    }

    private void finish(String reason) {
        running = false;
        select(previousSlot);
        if (reason != null) say(reason);
        say("Moved " + moved + " item(s)." + (skipped > 0 ? " " + skipped + " chest(s) did not open." : ""));
    }

    private void select(int slot) {
        if (player.inventory.currentItem == slot) return;
        player.inventory.currentItem = slot;
        player.sendQueue.addToSendQueue(new C09PacketHeldItemChange(slot));
    }

    private void say(String text) {
        player.addChatMessage(new ChatComponentText("[Auto Dump] " + text));
    }
}
