package com.projectinfinity.ae2statusui.mixin;

import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.security.IActionSource;
import com.projectinfinity.ae2statusui.server.RequesterWatch;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Keeps the result of an ME Requester's job submit, which it drops: see {@link RequesterWatch}. The call itself is
 * unchanged. @Pseudo: skipped when ME Requester is not installed.
 */
@Pseudo
@Mixin(targets = "com.almostreliable.merequester.requester.status.PlanState", remap = false)
public class MeRequesterPlanStateMixin {
    @Redirect(method = "handle", remap = false, require = 0, at = @At(value = "INVOKE", remap = false,
            target = "Lappeng/api/networking/crafting/ICraftingService;submitJob("
                    + "Lappeng/api/networking/crafting/ICraftingPlan;"
                    + "Lappeng/api/networking/crafting/ICraftingRequester;"
                    + "Lappeng/api/networking/crafting/ICraftingCPU;Z"
                    + "Lappeng/api/networking/security/IActionSource;)"
                    + "Lappeng/api/networking/crafting/ICraftingSubmitResult;"))
    private ICraftingSubmitResult ae2statusui$submit(ICraftingService service, ICraftingPlan plan,
                                                     ICraftingRequester requester, ICraftingCPU target,
                                                     boolean prioritizePower, IActionSource source) {
        ICraftingSubmitResult result = service.submitJob(plan, requester, target, prioritizePower, source);
        RequesterWatch.submitted(requester, plan, result);
        return result;
    }
}
