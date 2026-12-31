package com.projectinfinity.ae2statusui.mixin;

import appeng.api.networking.crafting.CalculationStrategy;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.me.service.CraftingService;
import com.projectinfinity.ae2statusui.server.CalcLog;
import java.util.concurrent.Future;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Notes when AE2 starts building a crafting calculation, so CraftingCalculationMixin can count the build (an
 * inventory snapshot on the server thread) as server time. A constructor can't be injected before its TAIL.
 */
@Mixin(value = CraftingService.class, remap = false)
public class CraftingServiceMixin {
    @Inject(method = "beginCraftingCalculation", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$begin(Level level, ICraftingSimulationRequester simRequester, AEKey what, long amount,
                                   CalculationStrategy strategy, CallbackInfoReturnable<Future<ICraftingPlan>> cir) {
        try {
            CalcLog.building(simRequester, what, amount);
        } catch (Throwable t) {
            CalcLog.failed(t);
        }
    }
}
