package dev.mcbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraft.util.IChatComponent;
import org.lwjgl.input.Keyboard;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The use_screen tool: mouse and keyboard input to menus (and keys in the world), through
 * {@link InputInjector}. Every step is split into parts of one tick each; the game reads the queued events
 * in the same tick. A frame is drawn between two parts, because mod screens (ModularUI) work out what the
 * pointer is over while drawing, and several ticks can run between two frames.
 */
final class ScreenControl {
    private static final int MAX_STEPS = 50;
    private static final int LIMIT = 600;
    private static final int MAX_TEXT = 256;
    private static final int MAX_NOTCHES = 20;
    /** Characters typed in one tick; the libraries' event queues are small. */
    private static final int TEXT_CHUNK = 32;
    private static final int DRAG_MOVES = 5;
    private static final int MAX_DRAG_MOVES = 60;
    private static final int DRAG_PIXELS = 16;
    /** Ticks left after a step, so that a screen that waits for the server can appear. */
    private static final int SETTLE_TICKS = 4;
    /** Ticks between moving the pointer and pressing or scrolling: ModularUI 2 notices what is under it late. */
    private static final int HOVER_TICKS = 2;
    /** The most ticks to wait for a frame, in case none are drawn. */
    private static final int FRAME_TICKS = 10;

    private static final class Part {
        final Runnable input;
        int pause;
        final boolean needsScreen;
        boolean endsStep;

        Part(boolean needsScreen, int pause, Runnable input) {
            this.needsScreen = needsScreen;
            this.pause = pause;
            this.input = input;
        }
    }

    private static final class Sequence implements Action {
        final Deque<Part> parts = new ArrayDeque<>();
        /** The width of the picture the caller's coordinates are in, over the window's. */
        double imagePerWindow = 1;
        int steps;
        int stepsDone;
        int wait;
        /** {@link ActionRunner#frames} when the last part ran. */
        private int ranAtFrame = -1;
        private int noFrame;

        @Override
        public String name() {
            return "use_screen";
        }

        @Override
        public boolean needsWorld() {
            return false;
        }

        @Override
        public int limit() {
            return LIMIT;
        }

        @Override
        public void start() {}

        @Override
        public String tick() {
            InputInjector.reassert();
            if (wait > 0) {
                wait--;
                return null;
            }
            if (ActionRunner.frames == ranAtFrame && noFrame++ < FRAME_TICKS) return null;
            noFrame = 0;
            Part part = parts.poll();
            if (part == null) return "finished";
            if (part.needsScreen && Minecraft.getMinecraft().currentScreen == null) return "no screen is open";
            try {
                part.input.run();
            } catch (IllegalArgumentException e) {
                return "failed: " + e.getMessage();
            }
            ranAtFrame = ActionRunner.frames;
            wait = part.pause;
            if (part.endsStep) stepsDone++;
            return null;
        }

        @Override
        public void stop(String reason) {
            parts.clear();
            InputInjector.releaseAll();
        }

        @Override
        public JsonObject progress() {
            JsonObject o = new JsonObject();
            o.addProperty("steps", steps);
            o.addProperty("steps_done", stepsDone);
            for (Map.Entry<String, JsonElement> e : ScreenInfo.describe(imagePerWindow).entrySet()) {
                o.add(e.getKey(), e.getValue());
            }
            return o;
        }
    }

    private ScreenControl() {}

    /**
     * Checks every step and makes the action, so that nothing runs unless all steps are valid. Called on the
     * game thread by {@link ActionRunner#run}; changes nothing. Works on the main menu, with no world.
     *
     * <p>Arguments: image_width (optional; the width of the picture that x and y are pixels of, default the
     * window width) and steps (0-50, default none: just read the screen).
     */
    static Action create(JsonObject args) {
        Minecraft mc = Minecraft.getMinecraft();
        Sequence s = new Sequence();
        double imageWidth = Args.number(args, "image_width", mc.displayWidth);
        if (imageWidth < 1 || mc.displayWidth < 1) {
            throw new IllegalArgumentException("image_width must be positive");
        }
        s.imagePerWindow = imageWidth / mc.displayWidth;
        JsonArray steps = Args.array(args, "steps");
        if (steps.size() > MAX_STEPS) throw new IllegalArgumentException("give at most " + MAX_STEPS + " steps");
        s.steps = steps.size();
        for (int i = 0; i < steps.size(); i++) {
            try {
                if (!steps.get(i).isJsonObject()) throw new IllegalArgumentException("must be an object");
                s.parts.addAll(step(steps.get(i).getAsJsonObject(), s.imagePerWindow));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("step " + (i + 1) + ": " + e.getMessage());
            }
        }
        int ticks = 0;
        for (Part part : s.parts) ticks += 1 + part.pause;
        // One more tick ends the action.
        if (ticks >= LIMIT) throw new IllegalArgumentException("the steps need " + ticks + " ticks, at most "
                + (LIMIT - 1) + " fit in one call");
        return s;
    }

    private static List<Part> step(JsonObject step, double scale) {
        String kind = Args.string(step, "do");
        List<Part> parts = new ArrayList<>();
        switch (kind) {
            case "move" -> parts.add(move(point(step, "x", "y", scale), SETTLE_TICKS));
            case "click", "drag" -> {
                int[] from = point(step, "x", "y", scale);
                int[] to = kind.equals("drag") ? point(step, "to_x", "to_y", scale) : null;
                int button = button(step);
                parts.add(move(from, HOVER_TICKS));
                parts.add(new Part(true, 0, () -> {
                    if (button == 0) refuseChatCommandClick(from);
                    InputInjector.buttonDown(button);
                }));
                if (to == null && Args.bool(step, "double", false)) {
                    // Both presses must fall within the game's 250 ms.
                    parts.add(new Part(false, 0, () -> InputInjector.buttonUp(button)));
                    parts.add(new Part(true, 0, () -> InputInjector.buttonDown(button)));
                }
                if (to != null) {
                    // A move where it was pressed, so that a drag over slots counts the first one too.
                    parts.add(move(from, 0));
                    // Short enough not to jump over a slot (at least 36 pixels wide above GUI scale 1).
                    int far = Math.max(Math.abs(to[0] - from[0]), Math.abs(to[1] - from[1]));
                    int moves = Math.max(DRAG_MOVES, Math.min(MAX_DRAG_MOVES, (far + DRAG_PIXELS - 1) / DRAG_PIXELS));
                    for (int i = 1; i <= moves; i++) {
                        int x = from[0] + (to[0] - from[0]) * i / moves;
                        int y = from[1] + (to[1] - from[1]) * i / moves;
                        parts.add(move(new int[] {x, y}, 0));
                    }
                }
                // The press may have closed the screen; the button is released all the same.
                parts.add(new Part(false, SETTLE_TICKS, () -> InputInjector.buttonUp(button)));
            }
            case "scroll" -> {
                int[] at = point(step, "x", "y", scale);
                double amount = Args.number(step, "amount");
                if (amount == 0 || Math.abs(amount) > MAX_NOTCHES) {
                    throw new IllegalArgumentException("amount must be from -" + MAX_NOTCHES + " to " + MAX_NOTCHES
                            + ", not 0");
                }
                int direction = amount > 0 ? 1 : -1;
                parts.add(move(at, HOVER_TICKS));
                for (int i = (int) Math.ceil(Math.abs(amount)); i > 0; i--) {
                    parts.add(new Part(true, i == 1 ? SETTLE_TICKS : 0, () -> InputInjector.wheel(direction)));
                }
            }
            case "key" -> {
                int code = keyCode(Args.string(step, "key"));
                boolean shift = hasModifier(step, "shift");
                boolean ctrl = hasModifier(step, "ctrl");
                boolean alt = hasModifier(step, "alt");
                char character = character(code, shift, ctrl);
                parts.add(new Part(false, 0, () -> {
                    if (code == Keyboard.KEY_RETURN || code == Keyboard.KEY_NUMPADENTER) refuseChatCommand();
                    if (!ctrl && !alt && ChatAllowedCharacters.isAllowedCharacter(character)) {
                        InputInjector.textInput(String.valueOf(character));
                    }
                    InputInjector.keyDown(code, character);
                }));
                parts.add(new Part(false, SETTLE_TICKS, () -> InputInjector.keyUp(code)));
            }
            case "text" -> {
                String text = Args.string(step, "text");
                if (text.length() > MAX_TEXT) {
                    throw new IllegalArgumentException("text is longer than " + MAX_TEXT + " characters");
                }
                for (int i = 0; i < text.length(); i++) {
                    if (!ChatAllowedCharacters.isAllowedCharacter(text.charAt(i))) {
                        throw new IllegalArgumentException("text holds a character that cannot be typed; "
                                + "press enter, tab or backspace with a key step");
                    }
                }
                for (int i = 0; i == 0 || i < text.length(); i += TEXT_CHUNK) {
                    String chunk = text.substring(i, Math.min(i + TEXT_CHUNK, text.length()));
                    boolean last = i + TEXT_CHUNK >= text.length();
                    parts.add(new Part(true, last ? SETTLE_TICKS : 0, () -> {
                        if (!chunk.isEmpty()) InputInjector.type(chunk);
                    }));
                }
            }
            case "wait" -> parts.add(new Part(false, Args.integer(step, "ticks", 1, LIMIT) - 1, () -> {}));
            case "slot" -> {
                ScreenInfo.checkSlotStep(step);
                parts.add(new Part(true, SETTLE_TICKS, () -> ScreenInfo.clickSlot(step)));
            }
            default -> throw new IllegalArgumentException("do must be click, drag, move, scroll, key, text, wait or slot");
        }
        holdModifiers(step, parts);
        parts.get(parts.size() - 1).endsStep = true;
        return parts;
    }

    /** Presses the step's modifiers a tick before it and releases them a tick after. */
    private static void holdModifiers(JsonObject step, List<Part> parts) {
        List<Integer> codes = new ArrayList<>();
        if (hasModifier(step, "shift")) codes.add(Keyboard.KEY_LSHIFT);
        if (hasModifier(step, "ctrl")) {
            codes.add(Keyboard.KEY_LCONTROL);
            // On a Mac the game reads Command for Ctrl.
            if (Minecraft.isRunningOnMac) codes.add(Keyboard.KEY_LMETA);
        }
        if (hasModifier(step, "alt")) codes.add(Keyboard.KEY_LMENU);
        if (codes.isEmpty()) return;
        Part last = parts.get(parts.size() - 1);
        int settle = last.pause;
        last.pause = 0;
        parts.add(0, new Part(false, 0, () -> {
            for (int code : codes) InputInjector.keyDown(code, (char) 0);
        }));
        parts.add(new Part(false, settle, () -> {
            for (int code : codes) InputInjector.keyUp(code);
        }));
    }

    private static boolean hasModifier(JsonObject step, String name) {
        boolean found = false;
        for (JsonElement e : Args.array(step, "modifiers")) {
            String value = e.isJsonPrimitive() ? e.getAsString() : "";
            if (!value.equals("shift") && !value.equals("ctrl") && !value.equals("alt")) {
                throw new IllegalArgumentException("modifiers may only be shift, ctrl and alt");
            }
            found |= value.equals(name);
        }
        return found;
    }

    private static Part move(int[] to, int pause) {
        return new Part(true, pause, () -> InputInjector.move(to[0], to[1]));
    }

    /** Picture pixels from the top left to window pixels from the bottom left. */
    private static int[] point(JsonObject step, String xName, String yName, double imagePerWindow) {
        Minecraft mc = Minecraft.getMinecraft();
        double x = Args.number(step, xName);
        double y = Args.number(step, yName);
        double width = mc.displayWidth * imagePerWindow;
        double height = mc.displayHeight * imagePerWindow;
        if (x < 0 || y < 0 || x >= width || y >= height) {
            throw new IllegalArgumentException("point " + x + "," + y + " is outside the " + Math.round(width) + "x"
                    + Math.round(height) + " picture");
        }
        int windowX = Math.min(mc.displayWidth - 1, (int) (x / imagePerWindow));
        int windowY = Math.max(0, mc.displayHeight - 1 - (int) (y / imagePerWindow));
        return new int[] {windowX, windowY};
    }

    private static int button(JsonObject step) {
        if (!Args.has(step, "button")) return 0;
        return switch (Args.string(step, "button")) {
            case "left" -> 0;
            case "right" -> 1;
            case "middle" -> 2;
            default -> throw new IllegalArgumentException("button must be left, right or middle");
        };
    }

    private static int keyCode(String name) {
        String key = name.toUpperCase(Locale.ROOT);
        key = switch (key) {
            case "ENTER" -> "RETURN";
            case "BACKSPACE" -> "BACK";
            case "ESC" -> "ESCAPE";
            case "SHIFT" -> "LSHIFT";
            case "CTRL", "CONTROL" -> "LCONTROL";
            case "ALT" -> "LMENU";
            case "PAGEUP" -> "PRIOR";
            case "PAGEDOWN" -> "NEXT";
            default -> key;
        };
        int code = Keyboard.getKeyIndex(key);
        if (code == Keyboard.KEY_NONE) throw new IllegalArgumentException("unknown key: " + name);
        return code;
    }

    /** What a US keyboard types with this key; 0 if nothing. */
    private static char character(int code, boolean shift, boolean ctrl) {
        switch (code) {
            case Keyboard.KEY_RETURN, Keyboard.KEY_NUMPADENTER:
                return '\r';
            case Keyboard.KEY_BACK:
                return '\b';
            case Keyboard.KEY_TAB:
                return '\t';
            case Keyboard.KEY_ESCAPE:
                return 27;
            case Keyboard.KEY_SPACE:
                return ' ';
            default:
                break;
        }
        String plain = "`-=[]\\;',./1234567890";
        String shifted = "~_+{}|:\"<>?!@#$%^&*()";
        int[] codes = {Keyboard.KEY_GRAVE, Keyboard.KEY_MINUS, Keyboard.KEY_EQUALS, Keyboard.KEY_LBRACKET,
                Keyboard.KEY_RBRACKET, Keyboard.KEY_BACKSLASH, Keyboard.KEY_SEMICOLON, Keyboard.KEY_APOSTROPHE,
                Keyboard.KEY_COMMA, Keyboard.KEY_PERIOD, Keyboard.KEY_SLASH, Keyboard.KEY_1, Keyboard.KEY_2,
                Keyboard.KEY_3, Keyboard.KEY_4, Keyboard.KEY_5, Keyboard.KEY_6, Keyboard.KEY_7, Keyboard.KEY_8,
                Keyboard.KEY_9, Keyboard.KEY_0};
        for (int i = 0; i < codes.length; i++) {
            if (codes[i] == code) return (shift ? shifted : plain).charAt(i);
        }
        String name = Keyboard.getKeyName(code);
        if (name == null || name.length() != 1 || name.charAt(0) < 'A' || name.charAt(0) > 'Z') return 0;
        char letter = name.charAt(0);
        // Text fields know Ctrl+A, C, V and X by their control characters.
        if (ctrl) return (char) (letter - 'A' + 1);
        return shift ? letter : (char) (letter - 'A' + 'a');
    }

    /** With runCommands off, Enter must not send a command from the chat screen. */
    private static void refuseChatCommand() {
        if (CommandRunner.enabled || !(Minecraft.getMinecraft().currentScreen instanceof GuiChat chat)) return;
        GuiTextField field = ReflectionHelper.getPrivateValue(GuiChat.class, chat, "field_146415_a", "inputField");
        if (field.getText().trim().startsWith("/")) refuse();
    }

    /** Nor may a click on a chat line that runs a command when clicked. */
    private static void refuseChatCommandClick(int[] at) {
        Minecraft mc = Minecraft.getMinecraft();
        if (CommandRunner.enabled || !(mc.currentScreen instanceof GuiChat)) return;
        IChatComponent clicked = mc.ingameGUI.getChatGUI().func_146236_a(at[0], at[1]);
        if (clicked == null) return;
        ClickEvent event = clicked.getChatStyle().getChatClickEvent();
        if (event != null && event.getAction() == ClickEvent.Action.RUN_COMMAND) refuse();
    }

    private static void refuse() {
        throw new IllegalArgumentException("running commands is switched off (runCommands in config/mcbridge.cfg)");
    }
}
