package com.projectinfinity.ae2statusui.mixin;

import appeng.api.stacks.AEKey;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingTreeNode;
import appeng.crafting.CraftingTreeProcess;
import appeng.crafting.inv.CraftingSimulationState;
import com.projectinfinity.ae2statusui.logic.CalcProbe;
import com.projectinfinity.ae2statusui.server.NodeKeyAccess;
import com.projectinfinity.ae2statusui.server.ProbeAccess;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells the calculation's {@link CalcProbe} each time AE2 tries crafting an item with one of its patterns, and how
 * many crafts. Counted before AE2 knows whether the try works, so tries that fail and are thrown away count too.
 * Runs on the calculation's thread. Read-only, and nothing here throws.
 */
@Mixin(value = CraftingTreeProcess.class, remap = false)
public class CraftingTreeProcessMixin {
    @Shadow(remap = false)
    @Final
    private CraftingTreeNode parent;
    @Shadow(remap = false)
    @Final
    private CraftingCalculation job;

    @Inject(method = "request", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$craft(CraftingSimulationState inv, long times, CallbackInfo ci) {
        try {
            CalcProbe<AEKey> probe = ((ProbeAccess) (Object) job).ae2statusui$probe();
            if (probe != null) {
                probe.craft(((NodeKeyAccess) (Object) parent).ae2statusui$what(), times);
            }
        } catch (Throwable ignored) {
            // never disturb AE2's planning
        }
    }
}
