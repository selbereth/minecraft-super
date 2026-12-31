package dev.autodump;

import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.Mod;
import cpw.mods.fml.common.event.FMLPreInitializationEvent;

/** Client only: it does nothing a player could not do by hand. */
@Mod(modid = "autodump", name = "Auto Dump", version = AutoDump.VERSION, acceptableRemoteVersions = "*")
public class AutoDump {

    public static final String VERSION = "0.1.0";

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent event) {
        if (!event.getSide().isClient()) return; // client classes are never touched on a server
        FMLCommonHandler.instance().bus().register(new Dumper(event.getSuggestedConfigurationFile()));
    }
}
