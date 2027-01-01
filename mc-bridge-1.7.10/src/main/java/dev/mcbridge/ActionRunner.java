package dev.mcbridge;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import cpw.mods.fml.client.registry.ClientRegistry;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiIngameMenu;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.GuiOpenEvent;
import net.minecraftforge.client.event.GuiScreenEvent;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;
import org.lwjgl.opengl.GL11;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Runs the one {@link Action} that controls the player, and everything that keeps that safe: the
 * playerControl switch, the stop key, the notice on screen, time limits, and restoring the game settings
 * it changes. Game state is only touched on the game thread; {@link #run}, {@link #await} and
 * {@link #stopByRequest} are called on HTTP threads.
 */
public final class ActionRunner {
    /** The playerControl setting of a new config/mcbridge.cfg. */
    private static final boolean DEFAULT_PLAYER_CONTROL = false;
    /** How long a request waits for an action; the MCP server gives up after 20 s. */
    private static final long WAIT_MS = 10_000;

    private static final class Run {
        final Action action;
        final CompletableFuture<JsonObject> done = new CompletableFuture<>();
        int ticks;
        boolean pauseOnLostFocus;
        boolean wasAlive;
        boolean forcedFocus;

        Run(Action action) {
            this.action = action;
        }
    }

    /** The playerControl setting in config/mcbridge.cfg. */
    static volatile boolean enabled = DEFAULT_PLAYER_CONTROL;
    /** Set by a stop request at once, in case the game thread is too busy to answer it in time. */
    private static volatile boolean stopRequested;

    private static Run current;
    private static JsonObject last;
    private static boolean ticking;
    /** Frames drawn so far; game thread only. */
    static int frames;
    private static KeyBinding stopKey;
    private static Path disableFile;

    private ActionRunner() {}

    /** Reads the setting and, if control is on, registers the stop key and the event handlers. */
    static void start(Path game, File configFile) {
        disableFile = game.resolve("mcbridge").resolve("DISABLE");
        Configuration config = new Configuration(configFile);
        boolean on = config.getBoolean("playerControl", "client", DEFAULT_PLAYER_CONTROL,
                "Let the control_player and use_screen tools move your character, click and type. "
                        + "An in-game key (default Backspace) stops them.");
        if (config.hasChanged()) config.save();
        if (!on) return;
        stopKey = new KeyBinding("key.mcbridge.stop", Keyboard.KEY_BACK, "key.categories.mcbridge");
        ClientRegistry.registerKeyBinding(stopKey);
        Events events = new Events();
        FMLCommonHandler.instance().bus().register(events);
        MinecraftForge.EVENT_BUS.register(events);
        enabled = true;
    }

    private static void requireEnabled() {
        if (!enabled) {
            throw new IllegalArgumentException("player control is switched off. The player can turn it on with "
                    + "playerControl=true in the client section of config/mcbridge.cfg, then restart the game.");
        }
    }

    /** Starts an action and waits up to 10 s for it to end. */
    static JsonObject run(Callable<Action> factory) throws Exception {
        requireEnabled();
        Run run = BridgeServer.onGameThread(() -> begin(factory.call()));
        return waitFor(run);
    }

    /** Waits up to 10 more seconds for the running action; with none running, gives the last result. */
    static JsonObject await() throws Exception {
        requireEnabled();
        Object state = BridgeServer.onGameThread(() -> current != null ? current : lastResult());
        return state instanceof Run run ? waitFor(run) : (JsonObject) state;
    }

    /** Ends the running action, if any. Answers even when control is off. */
    static JsonObject stopByRequest() throws Exception {
        stopRequested = true;
        return BridgeServer.onGameThread(() -> {
            boolean was = current != null;
            finish("stopped by request");
            JsonObject o = lastResult();
            o.addProperty("stopped_an_action", was);
            return o;
        });
    }

    /** The running action's name, or null. Game thread only. */
    static String running() {
        return current == null ? null : current.action.name();
    }

    private static JsonObject lastResult() {
        JsonObject o = new JsonObject();
        if (last != null) {
            for (Map.Entry<String, JsonElement> e : last.entrySet()) o.add(e.getKey(), e.getValue());
        }
        o.addProperty("running", false);
        return o;
    }

    private static JsonObject waitFor(Run run) throws Exception {
        try {
            JsonObject result = run.done.get(WAIT_MS, TimeUnit.MILLISECONDS);
            JsonObject copy = new JsonObject();
            for (Map.Entry<String, JsonElement> e : result.entrySet()) copy.add(e.getKey(), e.getValue());
            return copy;
        } catch (TimeoutException e) {
            JsonObject o = new JsonObject();
            o.addProperty("running", true);
            o.addProperty("action", run.action.name());
            try {
                o.add("progress", BridgeServer.onGameThread(() -> progress(run.action)));
            } catch (TimeoutException busy) {
                o.addProperty("note", "the game is busy, for example loading a world");
            }
            o.addProperty("next", "control_player {\"wait\":true} waits longer; stop_player ends it");
            return o;
        }
    }

    // Everything below runs on the game thread.

    private static Run begin(Action action) {
        if (current != null) {
            throw new IllegalArgumentException("another action is running (" + current.action.name()
                    + "); wait for it or call stop_player");
        }
        Minecraft mc = Minecraft.getMinecraft();
        boolean inWorld = mc.theWorld != null && mc.thePlayer != null;
        if (action.needsWorld()) {
            if (!inWorld) throw new IllegalArgumentException("not in a world");
            if (mc.thePlayer.getHealth() <= 0) throw new IllegalArgumentException("the player is dead");
            if (mc.currentScreen instanceof GuiIngameMenu) mc.displayGuiScreen(null);
        }
        Run run = new Run(action);
        run.wasAlive = inWorld && mc.thePlayer.getHealth() > 0;
        // The window is usually in the background while this runs: do not pause.
        run.pauseOnLostFocus = mc.gameSettings.pauseOnLostFocus;
        mc.gameSettings.pauseOnLostFocus = false;
        stopRequested = false;
        current = run;
        try {
            focus(run, mc);
            action.start();
        } catch (RuntimeException | Error e) {
            finish("could not start");
            throw e;
        }
        McBridge.LOGGER.info("MC Bridge controls the player: {}", action.name());
        return run;
    }

    /** Mining and other held buttons only work while the game thinks it has the mouse. */
    private static void focus(Run run, Minecraft mc) {
        if (mc.theWorld == null || mc.thePlayer == null || mc.currentScreen != null) return;
        if (!mc.inGameHasFocus) {
            mc.inGameHasFocus = true; // the cursor itself is not grabbed or moved
            run.forcedFocus = true;
            mc.leftClickCounter = 0;
        } else if (mc.leftClickCounter > 10) {
            mc.leftClickCounter = 0; // set to 10000 by a screen that has just closed
        }
    }

    private static void tick() {
        Run run = current;
        // A click such as Disconnect can make the game tick again before it returns.
        if (run == null || ticking) return;
        Minecraft mc = Minecraft.getMinecraft();
        boolean inWorld = mc.theWorld != null && mc.thePlayer != null;
        if (stopRequested) {
            finish("stopped by request");
        } else if (run.action.needsWorld() && !inWorld) {
            finish("left the world");
        } else if (run.wasAlive && inWorld && mc.thePlayer.getHealth() <= 0) {
            finish("the player died");
        } else if (run.ticks % 20 == 0 && Files.exists(disableFile)) {
            finish("MC Bridge was switched off (mcbridge/DISABLE)");
        } else if (run.ticks >= run.action.limit()) {
            finish("time limit");
        } else {
            run.ticks++;
            if (inWorld && mc.thePlayer.getHealth() > 0) run.wasAlive = true;
            focus(run, mc);
            String ended;
            ticking = true;
            try {
                ended = run.action.tick();
            } catch (Throwable t) {
                McBridge.LOGGER.warn("MC Bridge: {} failed", run.action.name(), t);
                ended = "failed: " + t.getClass().getSimpleName() + ": " + t.getMessage();
            } finally {
                ticking = false;
            }
            if (ended != null && current == run) finish(ended);
        }
    }

    /** True if the player, not the bridge, is holding the stop key or button. */
    private static boolean stopKeyDown() {
        int code = stopKey.getKeyCode();
        if (code == 0 || InputInjector.isHoldingKey(code)) return false;
        if (code > 0) return code < Keyboard.KEYBOARD_SIZE && Keyboard.isKeyDown(code);
        return Mouse.isCreated() && Mouse.isButtonDown(code + 100);
    }

    /** Ends the action, releases everything, restores the settings and answers the waiting request. */
    private static void finish(String reason) {
        Run run = current;
        if (run == null) return;
        current = null;
        Minecraft mc = Minecraft.getMinecraft();
        try {
            run.action.stop(reason);
        } catch (Throwable t) {
            McBridge.LOGGER.warn("MC Bridge: could not stop {}", run.action.name(), t);
        }
        try {
            InputInjector.releaseAll();
        } catch (Throwable t) {
            McBridge.LOGGER.warn("MC Bridge: could not release input", t);
        }
        mc.gameSettings.pauseOnLostFocus = run.pauseOnLostFocus;
        if (run.forcedFocus) mc.inGameHasFocus = false; // a click in the window grabs the mouse again
        JsonObject o = progress(run.action);
        o.addProperty("ended", reason);
        o.addProperty("running", false);
        last = o;
        run.done.complete(o);
    }

    private static JsonObject progress(Action action) {
        try {
            return action.progress();
        } catch (Throwable t) {
            McBridge.LOGGER.warn("MC Bridge: no progress from {}", action.name(), t);
            JsonObject o = new JsonObject();
            o.addProperty("progress_error", t.getClass().getSimpleName());
            return o;
        }
    }

    private static void drawNotice(int screenWidth) {
        Minecraft mc = Minecraft.getMinecraft();
        String text = "MC Bridge is controlling you. "
                + net.minecraft.client.settings.GameSettings.getKeyDisplayString(stopKey.getKeyCode()) + " stops it.";
        GL11.glPushAttrib(GL11.GL_ENABLE_BIT);
        GL11.glDisable(GL11.GL_LIGHTING);
        GL11.glDisable(GL11.GL_DEPTH_TEST);
        mc.fontRenderer.drawStringWithShadow(text, (screenWidth - mc.fontRenderer.getStringWidth(text)) / 2, 2, 0xFF5555);
        GL11.glColor4f(1, 1, 1, 1);
        GL11.glPopAttrib();
    }

    /** Registered only when player control is on. Public for Forge's event bus. */
    public static final class Events {
        @SubscribeEvent
        public void onClientTick(TickEvent.ClientTickEvent event) {
            if (event.phase != TickEvent.Phase.START || current == null) return;
            if (stopKeyDown()) finish("the player pressed the stop key");
            else tick();
        }

        /** Comes after the game's input events and before the movement keys are read. */
        @SubscribeEvent
        public void onPlayerTick(TickEvent.PlayerTickEvent event) {
            if (event.phase == TickEvent.Phase.START && current != null
                    && event.player == Minecraft.getMinecraft().thePlayer) {
                current.action.reassert();
            }
        }

        /** At the start restores held input; at the end catches a stop key press shorter than a tick. */
        @SubscribeEvent
        public void onRenderTick(TickEvent.RenderTickEvent event) {
            // The input library overwrites what the bridge holds with every frame's events.
            if (event.phase == TickEvent.Phase.START && current != null) InputInjector.reassert();
            if (event.phase == TickEvent.Phase.END) frames++;
            if (event.phase == TickEvent.Phase.END && current != null && stopKeyDown()) {
                finish("the player pressed the stop key");
            }
        }

        /**
         * With the window in the background, the game must not "ungrab" a mouse it never grabbed, which can
         * move the real cursor. It still releases the keys, as it would.
         */
        @SubscribeEvent(priority = EventPriority.LOWEST)
        public void onGuiOpen(GuiOpenEvent event) {
            Minecraft mc = Minecraft.getMinecraft();
            if (current == null || !current.forcedFocus || event.isCanceled() || event.gui == null
                    || Display.isActive()) return;
            mc.inGameHasFocus = false;
            KeyBinding.unPressAllKeys();
        }

        @SubscribeEvent
        public void onOverlay(RenderGameOverlayEvent.Post event) {
            if (current != null && event.type == RenderGameOverlayEvent.ElementType.ALL) {
                drawNotice(event.resolution.getScaledWidth());
            }
        }

        @SubscribeEvent
        public void onScreenDrawn(GuiScreenEvent.DrawScreenEvent.Post event) {
            if (current != null) drawNotice(event.gui.width);
        }
    }
}
