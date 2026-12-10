package com.projectinfinity.ae2statusui.mixin;

import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import java.util.List;
import java.util.Set;
import net.minecraft.core.Direction;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(value = PatternProviderLogic.class, remap = false)
public interface PatternProviderLogicAccessor {
    @Accessor(value = "host", remap = false)
    PatternProviderLogicHost ae2statusui$host();

    @Accessor(value = "mainNode", remap = false)
    IManagedGridNode ae2statusui$mainNode();

    @Accessor(value = "actionSource", remap = false)
    IActionSource ae2statusui$actionSource();

    @Accessor(value = "patternInputs", remap = false)
    Set<AEKey> ae2statusui$patternInputs();

    @Accessor(value = "sendList", remap = false)
    List<GenericStack> ae2statusui$sendList();

    @Accessor(value = "sendDirection", remap = false)
    Direction ae2statusui$sendDirection();

    /** The sides AE2 really pushes to: not toward another provider, or an interface of the same network. */
    @Invoker(value = "getActiveSides", remap = false)
    Set<Direction> ae2statusui$activeSides();
}
