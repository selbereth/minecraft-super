package com.projectinfinity.ae2statusui.mixin;

import appeng.api.config.Actionable;
import appeng.api.networking.energy.IEnergyService;
import appeng.api.stacks.AEKey;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.service.CraftingService;
import com.projectinfinity.ae2statusui.server.ProfileRecorder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Feeds the craft profile (see {@link ProfileRecorder}). Optional (require = 0): if AE2 changes, the profile is
 * incomplete but nothing breaks.
 */
@Mixin(value = CraftingCpuLogic.class, remap = false)
public class CraftingCpuLogicProfileMixin {
    @Inject(method = "tickCraftingLogic", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$profileTick(IEnergyService energy, CraftingService service, CallbackInfo ci) {
        ProfileRecorder.tick(this);
    }

    @Inject(method = "insert", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$profileInsert(AEKey what, long amount, Actionable type,
                                           CallbackInfoReturnable<Long> cir) {
        ProfileRecorder.insert(this, what, amount, type);
    }

    @Inject(method = "finishJob", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$profileFinish(boolean success, CallbackInfo ci) {
        ProfileRecorder.finish(this, success);
    }
}
