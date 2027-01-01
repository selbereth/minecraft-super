package dev.mcbridge;

import net.minecraft.client.settings.KeyBinding;
import org.lwjgl.input.Keyboard;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Key bindings an action holds down, set on the binding itself, so it works for unbound keys and keys that
 * share a button. Game thread only. Call {@link #reassert} in every {@link Action#tick} and
 * {@link Action#reassert}, and {@link #releaseAll} in {@link Action#stop}.
 *
 * <p>A binding on Shift, Ctrl or Alt (sneak and sprint by default) also makes that key read as down. The
 * Controlling mod (in GT New Horizons) ignores such a binding unless the keyboard says so. The library can
 * release the key again between frames (SDL does for Shift when Windows says it is up), which also
 * unpresses the binding, so both are written again just before the player moves.
 */
final class HeldKeys {
    private final Set<KeyBinding> held = new LinkedHashSet<>();

    void hold(KeyBinding key) {
        held.add(key);
        key.pressed = true;
        if (isModifier(key.getKeyCode())) InputInjector.holdState(key.getKeyCode());
    }

    void release(KeyBinding key) {
        if (held.remove(key)) unpress(key);
    }

    void reassert() {
        for (KeyBinding key : held) key.pressed = true;
        InputInjector.reassert();
    }

    void releaseAll() {
        for (KeyBinding key : held) unpress(key);
        held.clear();
    }

    private static void unpress(KeyBinding key) {
        key.unpressKey();
        if (isModifier(key.getKeyCode())) InputInjector.releaseState(key.getKeyCode());
    }

    private static boolean isModifier(int code) {
        return code == Keyboard.KEY_LSHIFT || code == Keyboard.KEY_RSHIFT || code == Keyboard.KEY_LCONTROL
                || code == Keyboard.KEY_RCONTROL || code == Keyboard.KEY_LMENU || code == Keyboard.KEY_RMENU;
    }

    /**
     * One press, as isPressed() sees it: what a single click of the bound button gives. Attack, use,
     * inventory, drop and the like act on this; holding alone does not start them.
     */
    static void press(KeyBinding key) {
        key.pressTime++;
    }
}
