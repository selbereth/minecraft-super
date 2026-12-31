package com.projectinfinity.ae2statusui.mixin;

import com.extendedae_plus.network.SetBlockHighlightS2CPacket;
import com.projectinfinity.ae2statusui.client.LocateTracker;
import com.projectinfinity.ae2statusui.compat.HighlightData;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkEvent;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Observe-only: lets us see ExtendedAE Plus's provider highlight packet without changing how it is handled.
 * @Pseudo: when ExtendedAE Plus is not installed the target is missing and this mixin is silently skipped.
 */
@Pseudo
@Mixin(value = SetBlockHighlightS2CPacket.class, remap = false)
public abstract class ExtendedAePlusHighlightMixin implements HighlightData {
    @Shadow
    @Final
    private BlockPos pos;
    @Shadow
    @Final
    private Direction face;
    @Shadow
    @Final
    private ResourceLocation dim;
    @Shadow
    @Final
    private long durationMillis;

    @Override
    public BlockPos ae2statusui$pos() {
        return pos;
    }

    @Override
    public Direction ae2statusui$face() {
        return face;
    }

    @Override
    public ResourceLocation ae2statusui$dim() {
        return dim;
    }

    @Override
    public long ae2statusui$duration() {
        return durationMillis;
    }

    @Inject(method = "handle", at = @At("HEAD"), remap = false, require = 0)
    private static void ae2statusui$observe(SetBlockHighlightS2CPacket msg, Supplier<NetworkEvent.Context> ctx,
                                            CallbackInfo ci) {
        try {
            HighlightData data = (HighlightData) (Object) msg;
            BlockPos p = data.ae2statusui$pos();
            Direction f = data.ae2statusui$face();
            ResourceLocation d = data.ae2statusui$dim();
            long dur = data.ae2statusui$duration();
            // The handler runs on the network thread; our work needs the client thread.
            Minecraft.getInstance().execute(() -> LocateTracker.onProviderHighlight(p, f, d, dur));
        } catch (Throwable ignored) {
            // never interfere with ExtendedAE Plus
        }
    }
}
