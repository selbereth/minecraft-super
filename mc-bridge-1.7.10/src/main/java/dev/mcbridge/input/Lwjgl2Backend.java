package dev.mcbridge.input;

import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/** LWJGL 2.9: state and event buffers that Display.update refills from the devices. */
final class Lwjgl2Backend extends InputBackend {
    private static final int KEY_EVENT_BYTES = 18;
    private static final int MOUSE_EVENT_BYTES = 22;
    /** A wheel notch as the Windows driver reports it. */
    private static final int NOTCH = 120;

    private final Field keyDown;
    private final Field keyEvents;
    private final Field buttonsDown;
    private final Field mouseEvents;
    private final Field x;
    private final Field y;
    private int lastX;
    private int lastY;

    Lwjgl2Backend() throws ReflectiveOperationException {
        Class<?> keyboard = Class.forName("org.lwjgl.input.Keyboard");
        Class<?> mouse = Class.forName("org.lwjgl.input.Mouse");
        keyDown = field(keyboard, "keyDownBuffer");
        keyEvents = field(keyboard, "readBuffer");
        buttonsDown = field(mouse, "buttons");
        mouseEvents = field(mouse, "readBuffer");
        x = field(mouse, "x");
        y = field(mouse, "y");
    }

    @Override
    protected void setKey(int code, boolean down) {
        put(keyDown, code, down);
    }

    @Override
    protected void setButton(int button, boolean down) {
        put(buttonsDown, button, down);
    }

    private static void put(Field field, int index, boolean down) {
        try {
            ByteBuffer states = (ByteBuffer) field.get(null);
            if (states != null && index >= 0 && index < states.limit()) states.put(index, (byte) (down ? 1 : 0));
        } catch (IllegalAccessException e) {
            throw broken(e);
        }
    }

    @Override
    protected void setPosition(int newX, int newY) {
        lastX = newX;
        lastY = newY;
        try {
            x.setInt(null, newX);
            y.setInt(null, newY);
        } catch (IllegalAccessException e) {
            throw broken(e);
        }
    }

    @Override
    protected void keyEvent(int code, char character, boolean down) {
        ByteBuffer events = append(keyEvents, KEY_EVENT_BYTES);
        if (events == null) return;
        events.putInt(code).put((byte) (down ? 1 : 0)).putInt(character).putLong(System.nanoTime()).put((byte) 0);
        events.flip();
    }

    @Override
    protected void mouseEvent(int button, boolean down, int wheel) {
        ByteBuffer events = append(mouseEvents, MOUSE_EVENT_BYTES);
        if (events == null) return;
        events.put((byte) button).put((byte) (down ? 1 : 0)).putInt(lastX).putInt(lastY).putInt(wheel * NOTCH)
                .putLong(System.nanoTime());
        events.flip();
    }

    /** The event buffer ready for one more event, keeping the unread ones; null if it is full. */
    private static ByteBuffer append(Field field, int bytes) {
        try {
            ByteBuffer events = (ByteBuffer) field.get(null);
            if (events == null) return null;
            events.compact();
            if (events.remaining() >= bytes) return events;
            events.flip();
            return null;
        } catch (IllegalAccessException e) {
            throw broken(e);
        }
    }
}
