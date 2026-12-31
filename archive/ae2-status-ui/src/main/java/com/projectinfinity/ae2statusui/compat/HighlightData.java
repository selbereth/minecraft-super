package com.projectinfinity.ae2statusui.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

/** Read access to ExtendedAE Plus's SetBlockHighlightS2CPacket fields, added to it by the mixin. */
public interface HighlightData {
    BlockPos ae2statusui$pos();

    @Nullable
    Direction ae2statusui$face();

    ResourceLocation ae2statusui$dim();

    long ae2statusui$duration();
}
