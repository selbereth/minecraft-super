package com.projectinfinity.ae2statusui.compat;

import appeng.api.stacks.AEKey;
import com.extendedae_plus.init.ModNetwork;
import com.extendedae_plus.network.crafting.CraftingMonitorOpenProviderC2SPacket;

/**
 * Optional ExtendedAE Plus bridge: sends the same packet its own crafting status button sends.
 * Only touch this class after checking ModList.isLoaded("extendedae_plus").
 */
public final class ExtendedAePlusCompat {
    public static final String MOD_ID = "extendedae_plus";

    private ExtendedAePlusCompat() {
    }

    public static void locateProvider(AEKey what) {
        ModNetwork.CHANNEL.sendToServer(new CraftingMonitorOpenProviderC2SPacket(what));
    }
}
