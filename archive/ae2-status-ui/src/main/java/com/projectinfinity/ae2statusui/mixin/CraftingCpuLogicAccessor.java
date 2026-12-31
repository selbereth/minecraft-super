package com.projectinfinity.ae2statusui.mixin;

import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ExecutingCraftingJob;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CraftingCpuLogic.class, remap = false)
public interface CraftingCpuLogicAccessor {
    @Accessor(value = "job", remap = false)
    ExecutingCraftingJob ae2statusui$job();

    @Accessor(value = "cluster", remap = false)
    CraftingCPUCluster ae2statusui$cluster();
}
