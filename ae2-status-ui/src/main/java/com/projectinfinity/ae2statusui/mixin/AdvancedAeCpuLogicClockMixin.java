package com.projectinfinity.ae2statusui.mixin;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.server.ServerClocks;
import java.util.function.Consumer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Same as {@link CraftingCpuLogicClockMixin}, for Advanced AE quantum computers. Skipped without that mod.
 * Advanced AE has its own ElapsedTimeTracker class, so the job's tracker is read by reflection, never shadowed.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public class AdvancedAeCpuLogicClockMixin {
    @Shadow(remap = false)
    public void addListener(Consumer<AEKey> listener) {
    }

    @Shadow(remap = false)
    public boolean hasJob() {
        return false;
    }

    @Inject(method = "<init>", at = @At("TAIL"), remap = false, require = 0)
    private void ae2statusui$watch(CallbackInfo ci) {
        addListener(key -> ServerClocks.changed(this, hasJob() ? ServerClocks.trackerOf(this) : null, key));
    }
}
