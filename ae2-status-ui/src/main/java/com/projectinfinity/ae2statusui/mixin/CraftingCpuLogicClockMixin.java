package com.projectinfinity.ae2statusui.mixin;

import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import com.projectinfinity.ae2statusui.server.ServerClocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Times every change of every crafting CPU on the server (see {@link ServerClocks}), using the listener AE2 itself
 * offers for its status screen. Optional (require = 0): if AE2 changes, the shared timers go away but nothing breaks.
 * Constructor injections only work at TAIL/RETURN.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public class CraftingCpuLogicClockMixin {
    @Inject(method = "<init>", at = @At("TAIL"), remap = false, require = 0)
    private void ae2statusui$watch(CraftingCPUCluster cluster, CallbackInfo ci) {
        CraftingCpuLogic self = (CraftingCpuLogic) (Object) this;
        self.addListener(key -> ServerClocks.changed(self, self.hasJob() ? self.getElapsedTimeTracker() : null, key));
    }
}
