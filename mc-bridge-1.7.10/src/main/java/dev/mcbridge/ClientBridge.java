package dev.mcbridge;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.common.gameevent.TickEvent;
import cpw.mods.fml.common.network.FMLNetworkEvent;
import dev.mcbridge.mcp.McpSetup;
import net.minecraft.client.Minecraft;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.common.config.Configuration;

import java.io.File;
import java.nio.file.Path;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.FutureTask;

/** Starts the bridge on a client and runs its reads on the game thread, between frames. */
public final class ClientBridge {
    private static final Queue<FutureTask<?>> TASKS = new ConcurrentLinkedQueue<>();

    static void start(File jar, File configFile) {
        Path game = Minecraft.getMinecraft().mcDataDir.toPath().toAbsolutePath().normalize();
        // Never let a bridge failure take the game down.
        try {
            FMLCommonHandler.instance().bus().register(new ClientBridge());
            MinecraftForge.EVENT_BUS.register(new CommandRunner());
            readCommandSetting(configFile);
            ActionRunner.start(game, configFile);
            BridgeServer.start(game);
        } catch (Throwable t) {
            McBridge.LOGGER.error("MC Bridge failed to start; the game continues without it", t);
        }
        try {
            setUpMcpServer(game, jar, configFile);
        } catch (Throwable t) {
            McBridge.LOGGER.error("MC Bridge could not set up its MCP server", t);
        }
    }

    private static void readCommandSetting(File configFile) {
        Configuration config = new Configuration(configFile);
        CommandRunner.enabled = config.getBoolean("runCommands", "client", true,
                "Let the run_command tool send slash commands as you, with your own permissions.");
        if (config.hasChanged()) config.save();
    }

    /** Puts the MCP server that Claude starts in place. See {@link McpSetup}. */
    private static void setUpMcpServer(Path game, File jar, File configFile) {
        if (jar == null || !jar.isFile()) return; // a development run from class folders
        Configuration config = new Configuration(configFile);
        boolean register = config.getBoolean("setUpClaude", "client", true,
                "Add the MC Bridge MCP server to <instance>/.mcp.json (used by Claude Code) when the game starts.");
        if (config.hasChanged()) config.save();
        boolean windows = System.getProperty("os.name").startsWith("Windows");
        Path java = new File(System.getProperty("java.home"), "bin/" + (windows ? "java.exe" : "java")).toPath();
        for (String message : McpSetup.run(game, jar.toPath(), java, windows, register)) {
            if (message.startsWith("!")) McBridge.LOGGER.warn("MC Bridge: {}", message.substring(1));
            else McBridge.LOGGER.info("MC Bridge: {}", message);
        }
    }

    // A server with the mod says so after each join, so forget the last one first.
    @SubscribeEvent
    public void onJoin(FMLNetworkEvent.ClientConnectedToServerEvent event) {
        Net.serverVersion = null;
    }

    @SubscribeEvent
    public void onLeave(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Net.serverVersion = null;
    }

    static void onGameThread(FutureTask<?> task) {
        TASKS.add(task);
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        // At the end of a frame the whole picture is drawn, and this also runs in menus and while paused.
        if (event.phase != TickEvent.Phase.END) return;
        for (FutureTask<?> task = TASKS.poll(); task != null; task = TASKS.poll()) task.run();
    }
}
