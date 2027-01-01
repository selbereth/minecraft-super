package dev.mcbridge;

import dev.mcbridge.input.InputBackend;

/**
 * Feeds mouse and keyboard input into the game's input library as if the devices had sent it, without the
 * operating system's mouse or keyboard. Both lwjgl3ify and plain LWJGL 2; see {@link InputBackend}. Game
 * thread only.
 *
 * <p>{@link #isHoldingKey} and {@link #releaseAll} are used by {@link ActionRunner}; keep their signatures.
 */
final class InputInjector {
    /** Made on first use, so that nothing touches the library unless input is sent. */
    private static InputBackend backend;

    private InputInjector() {}

    private static InputBackend backend() {
        if (backend == null) backend = InputBackend.detect();
        return backend;
    }

    /**
     * True while the key or button reads as down (Keyboard.isKeyDown or Mouse.isButtonDown) because of the
     * bridge, so that the runner does not take it for the player pressing the stop key.
     *
     * @param keyCode as a KeyBinding has it: an LWJGL key code, or a mouse button minus 100
     */
    static boolean isHoldingKey(int keyCode) {
        return backend != null && backend.isHoldingKey(keyCode);
    }

    /** Releases everything the bridge holds down. Safe to call at any time, also when it holds nothing. */
    static void releaseAll() {
        if (backend != null) backend.releaseAll();
    }

    /** Writes the held keys, buttons and pointer position again; call each tick while input is held. */
    static void reassert() {
        if (backend != null) backend.reassert();
    }

    static void holdState(int code) {
        backend().holdState(code);
    }

    static void releaseState(int code) {
        if (backend != null) backend.releaseState(code);
    }

    static void keyDown(int code, char character) {
        backend().keyDown(code, character);
    }

    static void keyUp(int code) {
        backend().keyUp(code);
    }

    static void type(String text) {
        backend().type(text);
    }

    static void textInput(String text) {
        backend().textInput(text);
    }

    /** x and y are window pixels from the bottom left. */
    static void move(int x, int y) {
        backend().move(x, y);
    }

    static void buttonDown(int button) {
        backend().buttonDown(button);
    }

    static void buttonUp(int button) {
        backend().buttonUp(button);
    }

    /** One notch: 1 is up, -1 down. */
    static void wheel(int direction) {
        backend().wheel(direction);
    }
}
