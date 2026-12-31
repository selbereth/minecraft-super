package com.projectinfinity.ae2statusui.client;

import appeng.menu.implementations.PatternProviderMenu;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import com.projectinfinity.ae2statusui.Ae2StatusUi;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.MenuAccess;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

/**
 * Hooks the screen swap. AE2 opens its own screen through MenuScreens; we let that happen and replace the
 * resulting screen in ScreenEvent.Opening, so other addons' mixins on AE2's screen classes are simply bypassed
 * (their screen object is created but never shown).
 */
public final class ClientEvents {
    public static final KeyMapping TOGGLE_KEY = new KeyMapping("key.ae2statusui.toggle", GLFW.GLFW_KEY_O,
            "key.categories.ae2statusui");

    /** True while we deliberately open AE2's original screen, so we do not swap it again. */
    private static boolean bypass;

    private ClientEvents() {
    }

    /** True for the two menu types we replace. Exact classes only: subclasses belong to other addons. */
    private static boolean isTargetMenu(AbstractContainerMenu menu) {
        Class<?> c = menu.getClass();
        return c == CraftingStatusMenu.class || c == CraftingCPUMenu.class;
    }

    public static void showOriginal(Session session) {
        session.primeOriginal();
        bypass = true;
        try {
            Minecraft.getInstance().setScreen(session.original);
        } finally {
            bypass = false;
        }
    }

    public static void showOurs(Session session) {
        if (session.mine != null) {
            Minecraft.getInstance().setScreen(session.mine);
        }
    }

    @Mod.EventBusSubscriber(modid = Ae2StatusUi.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.FORGE)
    public static final class ForgeBus {
        @SubscribeEvent
        public static void onOpening(ScreenEvent.Opening event) {
            Screen next = event.getNewScreen();
            // "Locate provider": ExtendedAE Plus makes the server open the provider's GUI. We do not want it, so
            // cancel that screen and close the container the normal way (close packet with the provider menu's id,
            // which MenuScreens has already made the client's current menu). The status menu was already closed
            // server-side by NetworkHooks.openScreen.
            if (next instanceof MenuAccess<?> providerAccess && providerAccess.getMenu() instanceof PatternProviderMenu
                    && LocateTracker.takeSuppressProviderScreen()) {
                event.setCanceled(true);
                Minecraft mc = Minecraft.getInstance();
                if (mc.player != null) {
                    mc.player.closeContainer();
                }
                return;
            }
            if (bypass || next == null || next instanceof StatusScreen) {
                return;
            }
            if (next instanceof MenuAccess<?> access && access.getMenu() instanceof CraftingCPUMenu menu
                    && isTargetMenu(menu)) {
                Session session = Session.open(menu, next);
                StatusScreen ours = new StatusScreen(session, next.getTitle());
                session.mine = ours;
                event.setNewScreen(ours);
            }
        }

        /** While the original AE2 screen is shown, the toggle key brings our screen back. */
        @SubscribeEvent
        public static void onKeyPressed(ScreenEvent.KeyPressed.Pre event) {
            Session session = Session.current();
            if (session != null && event.getScreen() == session.original
                    && TOGGLE_KEY.matches(event.getKeyCode(), event.getScanCode())) {
                event.setCanceled(true);
                showOurs(session);
            }
        }

        @SubscribeEvent
        public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
            Session.reset();
        }

        @SubscribeEvent
        public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
            Session.reset();
        }
    }

    @Mod.EventBusSubscriber(modid = Ae2StatusUi.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModBus {
        @SubscribeEvent
        public static void onRegisterKeys(RegisterKeyMappingsEvent event) {
            event.register(TOGGLE_KEY);
        }
    }
}
