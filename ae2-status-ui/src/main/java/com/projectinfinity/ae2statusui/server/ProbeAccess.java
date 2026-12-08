package com.projectinfinity.ae2statusui.server;

import appeng.api.stacks.AEKey;
import com.projectinfinity.ae2statusui.logic.CalcProbe;
import org.jetbrains.annotations.Nullable;

/** Added to AE2's CraftingCalculation by CraftingCalculationMixin: the probe that watches it. */
public interface ProbeAccess {
    @Nullable
    CalcProbe<AEKey> ae2statusui$probe();
}
