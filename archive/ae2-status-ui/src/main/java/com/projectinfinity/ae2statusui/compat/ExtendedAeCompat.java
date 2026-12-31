package com.projectinfinity.ae2statusui.compat;

import com.glodblock.github.extendedae.client.render.EAEHighlightHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Optional ExtendedAE bridge: reuses its highlight renderer so the machine box looks exactly like the provider box.
 * Only touch this class after checking ModList.isLoaded("expatternprovider").
 */
public final class ExtendedAeCompat {
    public static final String MOD_ID = "expatternprovider";

    private ExtendedAeCompat() {
    }

    public static void highlight(BlockPos pos, ResourceKey<Level> dim, long endTimeMs) {
        EAEHighlightHandler.highlight(pos, dim, endTimeMs);
    }
}
