package com.projectinfinity.ae2statusui.mixin;

import com.projectinfinity.ae2statusui.logic.RotatedEntries;
import java.util.Map;
import java.util.Set;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Starts each pass over a quantum computer job's tasks one task later. OmniSequence gives a job 2 ms per tick and
 * Advanced AE always starts at the first task, so blocked tasks at the front could starve ready ones forever.
 * Skipped without Advanced AE.
 */
@Pseudo
@Mixin(targets = "net.pedroksl.advanced_ae.common.logic.AdvCraftingCPULogic", remap = false)
public class AdvancedAeCpuLogicRotateMixin {
    @Unique
    private int ae2statusui$firstTask;

    @Redirect(method = "executeCrafting", remap = false, require = 0,
            at = @At(value = "INVOKE", target = "Ljava/util/Map;entrySet()Ljava/util/Set;", ordinal = 0, remap = false))
    private Set<Map.Entry<Object, Object>> ae2statusui$rotateTasks(Map<Object, Object> tasks) {
        return RotatedEntries.of(tasks, tasks.entrySet(), ae2statusui$firstTask++);
    }
}
