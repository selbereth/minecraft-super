package dev.mcbridge;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.File;

/**
 * MC Bridge for Minecraft 1.7.10 (GT New Horizons). The client half runs the local bridge for the
 * MCP server. The same jar on a server is optional and answers block reads. Only the
 * client's run_command tool changes anything, by sending a slash command as the player.
 */
@Mod(modid = McBridge.MODID, name = "MC Bridge", version = McBridge.VERSION, acceptableRemoteVersions = "*")
public class McBridge {
    public static final String MODID = "mcbridge";
    public static final String VERSION = "0.3.0";
    public static final Logger LOGGER = LogManager.getLogger(MODID);

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        Net.init();
        FMLCommonHandler.instance().bus().register(new ServerApi(event.getSuggestedConfigurationFile()));
        if (!event.getSide().isClient()) return; // client classes are never touched on a server
        File jar = event.getSourceFile();
        ClientBridge.start(jar, event.getSuggestedConfigurationFile());
    }
}
