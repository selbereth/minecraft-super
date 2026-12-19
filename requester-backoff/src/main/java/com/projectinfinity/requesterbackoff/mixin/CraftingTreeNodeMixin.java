package com.projectinfinity.requesterbackoff.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingTreeNode;
import appeng.crafting.inv.CraftingSimulationState;
import com.projectinfinity.requesterbackoff.CalculationAccess;
import com.projectinfinity.requesterbackoff.EnoughMissing;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CraftingTreeNode.class, remap = false)
public class CraftingTreeNodeMixin {
    @Shadow
    @Final
    private CraftingCalculation job;

    /** After AE2's own pause point, so the calculation still yields and can still be cancelled. */
    @Inject(method = "request", at = @At(value = "INVOKE", shift = At.Shift.AFTER,
            target = "Lappeng/crafting/CraftingCalculation;handlePausing()V"))
    private void requesterbackoff$stop(CraftingSimulationState inv, long amount, KeyCounter containerItems,
                                       CallbackInfo ci) {
        if (((CalculationAccess) job).requesterbackoff$enoughMissing()) {
            throw new EnoughMissing();
        }
    }
}
