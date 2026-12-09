package com.projectinfinity.ae2statusui.mixin;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.menu.me.crafting.CraftingStatusMenu;
import java.util.WeakHashMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(value = CraftingStatusMenu.class, remap = false)
public interface CraftingStatusMenuAccessor {
    /** The CPUs this menu has listed, with the serials the client knows them by. */
    @Accessor(value = "cpuSerialMap", remap = false)
    WeakHashMap<ICraftingCPU, Integer> ae2statusui$cpuSerialMap();
}
