package dev.mcbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Container;
import net.minecraft.inventory.Slot;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.List;

/** What is on the open screen, and clicks on its inventory slots. (Step S5 implements this.) Game thread only. */
final class ScreenInfo {
    private ScreenInfo() {}

    /** Longest list of buttons, slots or text fields that describe returns. */
    private static final int MAX_LIST = 300;
    /** Largest slot number a step may name. */
    private static final int MAX_SLOT = 100000;
    private static final List<String> CLICKS = Arrays.asList("left", "right", "shift", "drop", "drop_stack", "hotbar");
    /** Half a slot (18 pixels with its border, the item 16): from a slot's corner to the centre of its item. */
    private static final int SLOT_CENTRE = 8;

    /**
     * Describes the open screen. Never throws: modded screens can be odd, so skip what cannot be read.
     *
     * <p>Positions are the centres of things, in pixels from the top left of a picture that is
     * {@code mc.displayWidth * imagePerWindow} wide (1 gives window pixels). From GUI units:
     * pixel = unit * mc.displayWidth / screen.width * imagePerWindow (likewise for y with the height).
     *
     * <p>Returns: screen (class name, or null when none is open), window_width, window_height (of that
     * picture); when a screen is open: buttons [{text, x, y, enabled}] (visible ones of buttonList);
     * text_fields [{text, x, y, focused}] where found (optional); for a GuiContainer also slots
     * [{slot (slotNumber in the container), x, y, player (true for the player's own inventory), item
     * {id, damage, count, name}}] listing filled slots and, as {slot, x, y, player} without item, empty ones;
     * and cursor_item when a stack is on the cursor. Long lists may be cut with a "truncated" note.
     */
    static JsonObject describe(double imagePerWindow) {
        JsonObject o = new JsonObject();
        Minecraft mc = Minecraft.getMinecraft();
        o.addProperty("window_width", (int) Math.round(mc.displayWidth * imagePerWindow));
        o.addProperty("window_height", (int) Math.round(mc.displayHeight * imagePerWindow));

        GuiScreen screen = mc.currentScreen;
        if (screen == null) {
            o.addProperty("screen", (String) null);
            return o;
        }
        o.addProperty("screen", screen.getClass().getName());
        if (screen.width <= 0 || screen.height <= 0) return o;
        double sx = (double) mc.displayWidth * imagePerWindow / screen.width;
        double sy = (double) mc.displayHeight * imagePerWindow / screen.height;

        try {
            o.add("buttons", buttons(screen, sx, sy));
        } catch (RuntimeException e) {
            o.addProperty("buttons_error", e.getClass().getSimpleName());
        }
        try {
            JsonArray fields = textFields(screen, sx, sy);
            if (fields.size() > 0) o.add("text_fields", fields);
        } catch (RuntimeException e) {
            o.addProperty("text_fields_error", e.getClass().getSimpleName());
        }
        if (screen instanceof GuiContainer) {
            try {
                o.add("slots", slots((GuiContainer) screen, sx, sy, mc));
            } catch (RuntimeException e) {
                o.addProperty("slots_error", e.getClass().getSimpleName());
            }
        }
        try {
            if (mc.thePlayer != null) {
                ItemStack cursor = mc.thePlayer.inventory.getItemStack();
                if (cursor != null) o.add("cursor_item", item(cursor));
            }
        } catch (RuntimeException e) {
            o.addProperty("cursor_item_error", e.getClass().getSimpleName());
        }
        return o;
    }

    private static JsonArray buttons(GuiScreen screen, double sx, double sy) {
        JsonArray out = new JsonArray();
        if (screen.buttonList == null) return out;
        for (Object entry : screen.buttonList) {
            if (!(entry instanceof GuiButton)) continue;
            GuiButton b = (GuiButton) entry;
            if (!b.visible) continue;
            if (out.size() >= MAX_LIST) {
                out.add(truncated("buttons"));
                break;
            }
            JsonObject o = new JsonObject();
            o.addProperty("text", b.displayString == null ? "" : b.displayString);
            o.addProperty("x", px(b.xPosition + b.width / 2.0, sx));
            o.addProperty("y", px(b.yPosition + b.height / 2.0, sy));
            o.addProperty("enabled", b.enabled);
            out.add(o);
        }
        return out;
    }

    /** Text fields the screen keeps in its own fields (they are not in buttonList). */
    private static JsonArray textFields(GuiScreen screen, double sx, double sy) {
        JsonArray out = new JsonArray();
        for (Class<?> c = screen.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (!GuiTextField.class.isAssignableFrom(f.getType())) continue;
                Object value;
                try {
                    f.setAccessible(true);
                    value = f.get(screen);
                } catch (RuntimeException | IllegalAccessException e) {
                    continue; // a field the game will not show to us
                }
                if (!(value instanceof GuiTextField)) continue;
                if (out.size() >= MAX_LIST) {
                    out.add(truncated("text_fields"));
                    return out;
                }
                GuiTextField tf = (GuiTextField) value;
                if (!tf.visible) continue;
                JsonObject o = new JsonObject();
                o.addProperty("text", tf.text == null ? "" : tf.text);
                o.addProperty("x", px(tf.xPosition + tf.width / 2.0, sx));
                o.addProperty("y", px(tf.yPosition + tf.height / 2.0, sy));
                o.addProperty("focused", tf.isFocused);
                out.add(o);
            }
        }
        return out;
    }

    private static JsonArray slots(GuiContainer gui, double sx, double sy, Minecraft mc) {
        JsonArray out = new JsonArray();
        Container container = gui.inventorySlots;
        if (container == null || container.inventorySlots == null) return out;
        for (Object entry : container.inventorySlots) {
            if (!(entry instanceof Slot)) continue;
            if (out.size() >= MAX_LIST) {
                out.add(truncated("slots"));
                break;
            }
            Slot s = (Slot) entry;
            JsonObject o = new JsonObject();
            o.addProperty("slot", s.slotNumber);
            o.addProperty("x", px(gui.guiLeft + s.xDisplayPosition + SLOT_CENTRE, sx));
            o.addProperty("y", px(gui.guiTop + s.yDisplayPosition + SLOT_CENTRE, sy));
            o.addProperty("player", mc.thePlayer != null && s.inventory == mc.thePlayer.inventory);
            ItemStack stack = s.getStack();
            if (stack != null) {
                o.add("item", item(stack));
            }
            out.add(o);
        }
        return out;
    }

    private static JsonObject item(ItemStack stack) {
        JsonObject o = new JsonObject();
        o.addProperty("id", Item.itemRegistry.getNameForObject(stack.getItem()));
        o.addProperty("damage", stack.getItemDamage());
        o.addProperty("count", stack.stackSize);
        try {
            o.addProperty("name", stack.getDisplayName());
        } catch (RuntimeException e) {
            o.addProperty("name_error", e.getClass().getSimpleName()); // a mod's own naming code failed
        }
        return o;
    }

    private static JsonObject truncated(String what) {
        JsonObject o = new JsonObject();
        o.addProperty("truncated", "more " + what + " than " + MAX_LIST + " are not listed");
        return o;
    }

    /** Screen pixel of a GUI-unit coordinate, rounded. */
    private static int px(double unit, double scale) {
        return (int) Math.round(unit * scale);
    }

    /**
     * Checks a use_screen slot step before anything runs, without needing a screen. The step has: slot
     * (required, the number {@link #describe} gives), click ("left" default, "right", "shift" (move to the
     * other inventory), "drop" (one item), "drop_stack", "hotbar" (swap with a hotbar slot)), and hotbar
     * (0-8, required for click "hotbar"). Ignore "do" and "modifiers".
     *
     * @throws IllegalArgumentException if it is not valid
     */
    static void checkSlotStep(JsonObject step) {
        Args.integer(step, "slot", 0, MAX_SLOT);
        String click = Args.has(step, "click") ? Args.string(step, "click") : "left";
        if (!CLICKS.contains(click)) {
            throw new IllegalArgumentException("click must be one of " + CLICKS);
        }
        if (click.equals("hotbar")) {
            Args.integer(step, "hotbar", 0, 8);
        }
    }

    /**
     * Performs a checked slot step on the open GuiContainer through the screen's own handleMouseClick, as a
     * real click does: vanilla sends it with playerController.windowClick, and screens such as the creative
     * inventory or AE2 terminals handle their own slots.
     *
     * @throws IllegalArgumentException if no container screen is open or it has no such slot; the screen
     *     action then ends with "failed: ..."
     */
    static void clickSlot(JsonObject step) {
        checkSlotStep(step);
        int number = Args.integer(step, "slot", 0, MAX_SLOT);
        String click = Args.has(step, "click") ? Args.string(step, "click") : "left";

        Minecraft mc = Minecraft.getMinecraft();
        if (mc.thePlayer == null || mc.playerController == null || mc.theWorld == null) {
            throw new IllegalArgumentException("no world is loaded");
        }
        GuiScreen screen = mc.currentScreen;
        if (!(screen instanceof GuiContainer)) {
            throw new IllegalArgumentException("no container screen is open");
        }
        GuiContainer gui = (GuiContainer) screen;
        Container container = gui.inventorySlots;
        Slot slot = null;
        if (container != null && container.inventorySlots != null) {
            for (Object entry : container.inventorySlots) {
                if (entry instanceof Slot && ((Slot) entry).slotNumber == number) {
                    slot = (Slot) entry;
                    break;
                }
            }
        }
        if (slot == null) {
            throw new IllegalArgumentException("this screen has no slot " + number);
        }

        // Vanilla click modes: 0 pick up (button 0 left, 1 right), 1 shift-click, 2 swap with a hotbar
        // slot (button = hotbar index), 4 drop (button 0 one item, 1 the whole stack).
        int button;
        int mode;
        switch (click) {
            case "right":
                button = 1;
                mode = 0;
                break;
            case "shift":
                button = 0;
                mode = 1;
                break;
            case "drop":
                button = 0;
                mode = 4;
                break;
            case "drop_stack":
                button = 1;
                mode = 4;
                break;
            case "hotbar":
                button = Args.integer(step, "hotbar", 0, 8);
                mode = 2;
                break;
            default:
                button = 0;
                mode = 0;
                break;
        }

        GuiAccess.handleMouseClick(gui, slot, number, button, mode);
    }
}
