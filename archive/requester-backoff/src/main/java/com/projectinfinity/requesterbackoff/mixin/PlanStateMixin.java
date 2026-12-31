package com.projectinfinity.requesterbackoff.mixin;

import com.almostreliable.merequester.requester.RequesterBlockEntity;
import com.almostreliable.merequester.requester.status.LinkState;
import com.almostreliable.merequester.requester.status.RequestStatus;
import com.almostreliable.merequester.requester.status.StatusState;
import com.projectinfinity.requesterbackoff.Backoffs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts plans that ended with missing items, and forgets the count once a craft starts. */
@Mixin(targets = "com.almostreliable.merequester.requester.status.PlanState", remap = false)
public class PlanStateMixin {
    @Inject(method = "handle", at = @At("RETURN"))
    private void requesterbackoff$count(RequesterBlockEntity host, int slot, CallbackInfoReturnable<StatusState> cir) {
        StatusState result = cir.getReturnValue();
        if (result.type() == RequestStatus.MISSING) {
            Backoffs.row(host, slot).failed(Backoffs.request(host, slot), System.nanoTime() / 1_000_000);
        } else if (result instanceof LinkState) {
            Backoffs.row(host, slot).reset();
        }
    }
}
