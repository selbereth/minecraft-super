package com.projectinfinity.requesterbackoff.mixin;

import com.almostreliable.merequester.requester.RequesterBlockEntity;
import com.almostreliable.merequester.requester.status.StatusState;
import com.projectinfinity.requesterbackoff.Backoffs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** ME Requester plans again as soon as a plan comes back with missing items. Hold it in "missing" for a while. */
@Mixin(targets = "com.almostreliable.merequester.requester.status.MissingState", remap = false)
public class MissingStateMixin {
    @Shadow
    private com.almostreliable.merequester.requester.status.PlanState simulatedPlanState;

    @Inject(method = "handle", at = @At("HEAD"), cancellable = true)
    private void requesterbackoff$wait(RequesterBlockEntity host, int slot, CallbackInfoReturnable<StatusState> cir) {
        if (simulatedPlanState != null) return;
        // A row that no longer wants anything is left to ME Requester, which sets it idle.
        if (StatusState.IDLE.handle(host, slot) == StatusState.IDLE) return;
        if (Backoffs.row(host, slot).waiting(Backoffs.request(host, slot), System.nanoTime() / 1_000_000)) {
            cir.setReturnValue((StatusState) (Object) this);
        }
    }
}
