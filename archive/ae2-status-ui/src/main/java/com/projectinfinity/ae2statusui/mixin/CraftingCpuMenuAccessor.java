package com.projectinfinity.ae2statusui.mixin;

import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.menu.me.crafting.CraftingCPUMenu;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CraftingCPUMenu.class, remap = false)
public interface CraftingCpuMenuAccessor {
    @Accessor(value = "cpu", remap = false)
    CraftingCPUCluster ae2statusui$cpu();
}
