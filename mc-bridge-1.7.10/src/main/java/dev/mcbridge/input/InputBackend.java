package dev.mcbridge.input;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Mouse and keyboard input written into the input library: both the state that is polled (isKeyDown,
 * isButtonDown, getX) and the event queues that screens read. Reached by reflection, so that neither
 * library is needed to compile or to load. Game thread only.
 */
public abstract class InputBackend {
    private final Set<Integer> keys = new LinkedHashSet<>();
    private final Set<Integer> buttons = new LinkedHashSet<>();
    /** Keys that only read as down, with no press event. */
    private final Set<Integer> states = new LinkedHashSet<>();
    private boolean positioned;
    private int x;
    private int y;

    /** The backend for the library the game runs on: lwjgl3ify if present, else LWJGL 2. */
    public static InputBackend detect() {
        try {
            try {
                Class.forName("org.lwjglx.input.Keyboard");
            } catch (ClassNotFoundException e) {
                return new Lwjgl2Backend();
            }
            return new Lwjgl3ifyBackend();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot feed input into this version of the input library: " + e, e);
        }
    }

    public boolean isHoldingKey(int code) {
        return code >= 0 ? keys.contains(code) || states.contains(code) : buttons.contains(code + 100);
    }

    /** Makes a key read as down without a press event; call {@link #reassert} to keep it so. */
    public void holdState(int code) {
        states.add(code);
        setKey(code, true);
    }

    public void releaseState(int code) {
        if (states.remove(code) && !keys.contains(code)) setKey(code, false);
    }

    /** Also a press event, with the character it types (0 for none). */
    public void keyDown(int code, char character) {
        keys.add(code);
        setKey(code, true);
        keyEvent(code, character, true);
    }

    public void keyUp(int code) {
        if (!keys.remove(code)) return;
        setKey(code, false);
        keyEvent(code, (char) 0, false);
    }

    /** Characters as the system's text input gives them: press events without a key. */
    public void type(String text) {
        textInput(text);
        for (int i = 0; i < text.length(); i++) keyEvent(0, text.charAt(i), true);
    }

    /** What the system's text input reports beside the key events; only some libraries need it. */
    public void textInput(String text) {}

    /** Moves the pointer; x and y are window pixels from the bottom left, as Mouse.getX gives them. */
    public void move(int newX, int newY) {
        positioned = true;
        x = newX;
        y = newY;
        setPosition(x, y);
        mouseEvent(-1, false, 0);
    }

    public void buttonDown(int button) {
        buttons.add(button);
        setButton(button, true);
        mouseEvent(button, true, 0);
    }

    public void buttonUp(int button) {
        if (!buttons.remove(button)) return;
        setButton(button, false);
        mouseEvent(button, false, 0);
    }

    /** One wheel notch: 1 is up, -1 down. */
    public void wheel(int direction) {
        mouseEvent(-1, false, direction);
    }

    /** Writes the held state again: the library overwrites some of it with what the devices say. */
    public void reassert() {
        for (int code : keys) setKey(code, true);
        for (int code : states) setKey(code, true);
        for (int button : buttons) setButton(button, true);
        if (positioned) setPosition(x, y);
    }

    /** Releases everything held and lets go of the pointer. */
    public void releaseAll() {
        positioned = false;
        for (int button : buttons.toArray(new Integer[0])) buttonUp(button);
        for (int code : keys.toArray(new Integer[0])) keyUp(code);
        for (int code : states.toArray(new Integer[0])) releaseState(code);
    }

    protected abstract void setKey(int code, boolean down);

    protected abstract void keyEvent(int code, char character, boolean down);

    protected abstract void setButton(int button, boolean down);

    protected abstract void setPosition(int x, int y);

    /** button -1 for a movement or wheel event; wheel is -1, 0 or 1. */
    protected abstract void mouseEvent(int button, boolean down, int wheel);

    static Field field(Class<?> owner, String name) throws NoSuchFieldException {
        Field f = owner.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    static Method method(Class<?> owner, String name, Class<?>... types) throws NoSuchMethodException {
        Method m = owner.getDeclaredMethod(name, types);
        m.setAccessible(true);
        return m;
    }

    static IllegalStateException broken(Exception e) {
        return new IllegalStateException("cannot feed input: " + e, e);
    }
}
