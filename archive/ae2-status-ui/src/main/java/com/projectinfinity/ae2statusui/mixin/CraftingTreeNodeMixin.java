package com.projectinfinity.ae2statusui.mixin;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingTreeNode;
import appeng.crafting.CraftingTreeProcess;
import appeng.crafting.inv.CraftingSimulationState;
import com.projectinfinity.ae2statusui.logic.CalcProbe;
import com.projectinfinity.ae2statusui.server.NodeKeyAccess;
import com.projectinfinity.ae2statusui.server.ProbeAccess;
import java.util.ArrayList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Tells the calculation's {@link CalcProbe} each time AE2 asks for an item while planning, and how many patterns
 * it found for it. Runs on the calculation's thread. Read-only: nothing AE2 does changes, and nothing here throws.
 */
@Mixin(value = CraftingTreeNode.class, remap = false)
public class CraftingTreeNodeMixin implements NodeKeyAccess {
    @Shadow(remap = false)
    @Final
    private CraftingCalculation job;
    @Shadow(remap = false)
    @Final
    private AEKey what;
    @Shadow(remap = false)
    private ArrayList<CraftingTreeProcess> nodes;

    @Override
    public AEKey ae2statusui$what() {
        return what;
    }

    @Inject(method = "request", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$request(CraftingSimulationState inv, long requestedAmount, KeyCounter containerItems,
                                     CallbackInfo ci) {
        try {
            CalcProbe<AEKey> probe = ((ProbeAccess) (Object) job).ae2statusui$probe();
            if (probe != null) {
                probe.request(what);
            }
        } catch (Throwable ignored) {
            // never disturb AE2's planning
        }
    }

    @Inject(method = "buildChildPatterns", at = @At("RETURN"), remap = false, require = 0)
    private void ae2statusui$patterns(CallbackInfo ci) {
        try {
            CalcProbe<AEKey> probe = ((ProbeAccess) (Object) job).ae2statusui$probe();
            if (probe != null && nodes != null) {
                probe.patterns(what, nodes.size());
            }
        } catch (Throwable ignored) {
            // never disturb AE2's planning
        }
    }
}
