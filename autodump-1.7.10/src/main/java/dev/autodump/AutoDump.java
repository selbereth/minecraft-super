package dev.autodump;

import java.io.File;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/**
 * Works from the client alone, within the game's reach. A server that also has the mod moves the items itself, which
 * reaches farther. Neither side requires the other.
 */
@Mod(modid = "autodump", name = "Auto Dump", version = AutoDump.VERSION, acceptableRemoteVersions = "*")
public class AutoDump {

    public static final String VERSION = "0.2.0";

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        File config = event.getSuggestedConfigurationFile();
        Net.init();
        FMLCommonHandler.instance().bus().register(new ServerDumper(config));
        if (event.getSide().isClient()) { // client classes are never touched on a dedicated server
            FMLCommonHandler.instance().bus().register(new Dumper(config));
        }
    }
}
