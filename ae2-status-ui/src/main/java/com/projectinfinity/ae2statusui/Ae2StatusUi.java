package com.projectinfinity.ae2statusui;

import com.projectinfinity.ae2statusui.net.Net;
import com.projectinfinity.ae2statusui.server.CalcLog;
import com.projectinfinity.ae2statusui.server.CalcTracker;
import com.projectinfinity.ae2statusui.server.ServerClocks;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;

@Mod(Ae2StatusUi.MOD_ID)
public class Ae2StatusUi {
    public static final String MOD_ID = "ae2statusui";

    public Ae2StatusUi() {
        // The screen lives on the client (Dist.CLIENT event subscribers in ClientEvents). The network channel is
        // registered on both sides; a server with this mod can additionally tell clients the crafting tree.
        Net.register();
        // config/ae2statusui-common.toml: the "[AE2 calc]" server-time log (see CalcLog).
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, CalcLog.SPEC);
        MinecraftForge.EVENT_BUS.addListener(CalcLog::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(CalcTracker::onServerTick);
        MinecraftForge.EVENT_BUS.addListener(CalcTracker::onServerStopped);
        // Shared timers: turns the crafting CPUs' change reports into real changes once per tick (see ServerClocks).
        MinecraftForge.EVENT_BUS.addListener(ServerClocks::onServerTick);
    }
}
