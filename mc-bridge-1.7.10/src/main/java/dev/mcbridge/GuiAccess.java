package dev.mcbridge;

import cpw.mods.fml.relauncher.ReflectionHelper;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.inventory.Slot;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * The protected methods of screens that an access transformer cannot widen, called so that a subclass's
 * override runs. Each is found under its obfuscated and its development name. Game thread only.
 * Calling them is a fallback: mods that read the input library directly see nothing of it.
 */
final class GuiAccess {
    private GuiAccess() {}

    static void mouseClicked(GuiScreen screen, int x, int y, int button) {
        call(GuiScreen.class, screen, "func_73864_a", "mouseClicked",
                new Class<?>[] {int.class, int.class, int.class}, x, y, button);
    }

    static void mouseClickMove(GuiScreen screen, int x, int y, int button, long heldMs) {
        call(GuiScreen.class, screen, "func_146273_a", "mouseClickMove",
                new Class<?>[] {int.class, int.class, int.class, long.class}, x, y, button, heldMs);
    }

    static void mouseMovedOrUp(GuiScreen screen, int x, int y, int button) {
        call(GuiScreen.class, screen, "func_146286_b", "mouseMovedOrUp",
                new Class<?>[] {int.class, int.class, int.class}, x, y, button);
    }

    static void keyTyped(GuiScreen screen, char character, int key) {
        call(GuiScreen.class, screen, "func_73869_a", "keyTyped",
                new Class<?>[] {char.class, int.class}, character, key);
    }

    static void actionPerformed(GuiScreen screen, GuiButton button) {
        call(GuiScreen.class, screen, "func_146284_a", "actionPerformed",
                new Class<?>[] {GuiButton.class}, button);
    }

    /** A click on a slot as the screen handles it. slot may be null (outside the window, slotId -999). */
    static void handleMouseClick(GuiContainer screen, Slot slot, int slotId, int button, int mode) {
        call(GuiContainer.class, screen, "func_146984_a", "handleMouseClick",
                new Class<?>[] {Slot.class, int.class, int.class, int.class}, slot, slotId, button, mode);
    }

    private static <T> void call(Class<T> owner, T target, String obfuscated, String name, Class<?>[] types,
            Object... args) {
        Method method = ReflectionHelper.findMethod(owner, target, new String[] {obfuscated, name}, types);
        try {
            method.invoke(target, args);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        } catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException r) throw r;
            if (e.getCause() instanceof Error r) throw r;
            throw new IllegalStateException(e.getCause());
        }
    }
}
