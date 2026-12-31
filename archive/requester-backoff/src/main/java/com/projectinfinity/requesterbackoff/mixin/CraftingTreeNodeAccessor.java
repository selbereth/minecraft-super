package com.projectinfinity.requesterbackoff.mixin;

import appeng.api.stacks.KeyCounter;
import appeng.crafting.CraftBranchFailure;
import appeng.crafting.CraftingTreeNode;
import appeng.crafting.inv.CraftingSimulationState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = CraftingTreeNode.class, remap = false)
public interface CraftingTreeNodeAccessor {
    @Invoker("request")
    void requesterbackoff$invokeRequest(CraftingSimulationState inv, long amount, KeyCounter containerItems)
            throws CraftBranchFailure, InterruptedException;
}
