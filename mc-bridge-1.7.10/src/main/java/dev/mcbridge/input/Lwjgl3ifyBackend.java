package dev.mcbridge.input;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.Queue;

/**
 * lwjgl3ify (checked against 3.1.0). isKeyDown reads SDL's own key state array, isButtonDown a flags field
 * that every event pump overwrites, and the events come from queues in org.lwjglx.input.
 */
final class Lwjgl3ifyBackend extends InputBackend {
    private final Field keyState;
    private final Method toScancode;
    private final Method addKey;
    private final Constructor<?> newKey;
    private final Field keyQueue;
    private final Object press;
    private final Object release;
    private final Field buttonFlags;
    private final Method toSdlButton;
    private final Method addButton;
    private final Method addWheel;
    private final Field latestX;
    private final Field latestY;
    private final Field x;
    private final Field y;
    private final Method injectText;
    private final Constructor<?> newText;
    private final Field invertWheel;
    private final Field scrollSpeed;
    /** What the state array held before the bridge pressed a key. */
    private final Map<Integer, Byte> before = new HashMap<>();

    Lwjgl3ifyBackend() throws ReflectiveOperationException {
        Class<?> keyboard = Class.forName("org.lwjglx.input.Keyboard");
        Class<?> mouse = Class.forName("org.lwjglx.input.Mouse");
        Class<?> event = Class.forName("org.lwjglx.input.Keyboard$KeyEvent");
        Class<?> state = Class.forName("org.lwjglx.input.Keyboard$KeyState");
        keyState = field(keyboard, "sdlKeyPressedArray");
        toScancode = method(Class.forName("org.lwjglx.input.KeyCodes"), "lwjglToSdlScancode", int.class);
        addKey = method(keyboard, "addRawKeyEvent", event);
        newKey = event.getConstructor(int.class, int.class, int.class, state, long.class);
        keyQueue = field(keyboard, "eventQueue");
        press = field(state, "PRESS").get(null);
        release = field(state, "RELEASE").get(null);
        buttonFlags = field(mouse, "sdlMouseButtonFlags");
        toSdlButton = method(mouse, "lwjglToSdlMouseButton", int.class);
        addButton = method(mouse, "addButtonEvent", int.class, boolean.class);
        addWheel = method(mouse, "addWheelEvent", double.class);
        latestX = field(mouse, "latestX");
        latestY = field(mouse, "latestY");
        x = field(mouse, "x");
        y = field(mouse, "y");
        Class<?> text = Class.forName("me.eigenraven.lwjgl3ify.api.InputEvents$TextEvent");
        newText = text.getConstructor(String.class);
        injectText = Class.forName("me.eigenraven.lwjgl3ify.api.InputEvents").getMethod("injectTextEvent", text);
        invertWheel = field(Class.forName("me.eigenraven.lwjgl3ify.core.Config"), "INPUT_INVERT_WHEEL");
        scrollSpeed = field(Class.forName("me.eigenraven.lwjgl3ify.core.Config"), "INPUT_SCROLL_SPEED");
    }

    @Override
    protected void setKey(int code, boolean down) {
        try {
            ByteBuffer states = (ByteBuffer) keyState.get(null);
            int scancode = (Integer) toScancode.invoke(null, code);
            if (states == null || scancode <= 0 || scancode >= states.limit()) return;
            if (down) {
                if (!before.containsKey(scancode)) before.put(scancode, states.get(scancode));
                states.put(scancode, (byte) 1);
            } else {
                Byte old = before.remove(scancode);
                if (old != null) states.put(scancode, old);
            }
        } catch (ReflectiveOperationException e) {
            throw broken(e);
        }
    }

    @Override
    protected void keyEvent(int code, char character, boolean down) {
        try {
            // Keyboard.next() drops the head before it reads, so an empty queue would lose the first event.
            if (((Queue<?>) keyQueue.get(null)).isEmpty()) {
                addKey.invoke(null, newKey.newInstance(0, 0, 0, release, System.nanoTime()));
            }
            addKey.invoke(null, newKey.newInstance(code, code, (int) character, down ? press : release,
                    System.nanoTime()));
        } catch (ReflectiveOperationException e) {
            throw broken(e);
        }
    }

    /** Vanilla text fields take their characters from here, not from the key event. */
    @Override
    public void textInput(String text) {
        try {
            injectText.invoke(null, newText.newInstance(text));
        } catch (ReflectiveOperationException e) {
            throw broken(e);
        }
    }

    @Override
    protected void setButton(int button, boolean down) {
        try {
            int mask = 1 << ((Byte) toSdlButton.invoke(null, button) - 1);
            int flags = buttonFlags.getInt(null);
            buttonFlags.setInt(null, down ? flags | mask : flags & ~mask);
        } catch (ReflectiveOperationException e) {
            throw broken(e);
        }
    }

    @Override
    protected void setPosition(int newX, int newY) {
        try {
            latestX.setInt(null, newX);
            latestY.setInt(null, newY);
            x.setInt(null, newX);
            y.setInt(null, newY);
        } catch (IllegalAccessException e) {
            throw broken(e);
        }
    }

    @Override
    protected void mouseEvent(int button, boolean down, int wheel) {
        try {
            if (wheel != 0) {
                // addWheelEvent applies the player's inversion and speed settings; undo them, so that one call
                // is one notch and positive stays up.
                double notch = (invertWheel.getBoolean(null) ? -wheel : wheel) / scrollSpeed.getDouble(null);
                addWheel.invoke(null, notch);
            } else {
                addButton.invoke(null, button, down);
            }
        } catch (ReflectiveOperationException e) {
            throw broken(e);
        }
    }
}
