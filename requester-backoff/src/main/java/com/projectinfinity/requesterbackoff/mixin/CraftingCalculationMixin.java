package com.projectinfinity.requesterbackoff.mixin;

import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingPlan;
import appeng.crafting.CraftingTreeNode;
import appeng.crafting.inv.CraftingSimulationState;
import com.almostreliable.merequester.requester.RequesterBlockEntity;
import com.mojang.logging.LogUtils;
import com.projectinfinity.requesterbackoff.CalculationAccess;
import com.projectinfinity.requesterbackoff.EnoughMissing;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * For an ME Requester's calculation only: end the listing pass at {@link EnoughMissing#LIMIT} missing items. Anyone
 * else's calculation still lists everything.
 */
@Mixin(value = CraftingCalculation.class, remap = false)
public class CraftingCalculationMixin implements CalculationAccess {
    @Shadow
    @Final
    ICraftingSimulationRequester simRequester;
    @Shadow
    @Final
    private KeyCounter missing;
    @Shadow
    @Final
    private AEKey output;
    @Shadow
    private boolean simulate;

    @Unique
    private Boolean requesterbackoff$requester;
    @Unique
    private long requesterbackoff$attemptStart;

    @Override
    public boolean requesterbackoff$enoughMissing() {
        if (!simulate || missing.size() < EnoughMissing.LIMIT) {
            return false;
        }
        if (requesterbackoff$requester == null) {
            var source = simRequester.getActionSource();
            requesterbackoff$requester = source != null
                    && source.machine().orElse(null) instanceof RequesterBlockEntity;
        }
        return requesterbackoff$requester;
    }

    /** Catching here leaves AE2 to build its usual "missing items" plan from what was found. */
    @Redirect(method = "runCraftAttempt", at = @At(value = "INVOKE",
            target = "Lappeng/crafting/CraftingTreeNode;request(Lappeng/crafting/inv/CraftingSimulationState;JLappeng/api/stacks/KeyCounter;)V"))
    private void requesterbackoff$request(CraftingTreeNode tree, CraftingSimulationState inv, long amount,
                                          KeyCounter containerItems)
            throws appeng.crafting.CraftBranchFailure, InterruptedException {
        try {
            ((CraftingTreeNodeAccessor) tree).requesterbackoff$invokeRequest(inv, amount, containerItems);
        } catch (EnoughMissing e) {
            // the plan carries the items found so far
        }
    }

    @Inject(method = "runCraftAttempt", at = @At("HEAD"))
    private void requesterbackoff$attempt(boolean simulating, long amount, CallbackInfoReturnable<CraftingPlan> cir) {
        requesterbackoff$attemptStart = System.nanoTime();
    }

    /** Says which pass a slow calculation spends its time in. */
    @Inject(method = "runCraftAttempt", at = @At("RETURN"))
    private void requesterbackoff$attemptDone(boolean simulating, long amount,
                                              CallbackInfoReturnable<CraftingPlan> cir) {
        long seconds = (System.nanoTime() - requesterbackoff$attemptStart) / 1_000_000_000;
        if (seconds >= 30) {
            LogUtils.getLogger().info("[requesterbackoff] {} pass for {} x{} took {} s, {} missing items",
                    simulating ? "listing" : "planning", output.getId(), amount, seconds, missing.size());
        }
    }
}
