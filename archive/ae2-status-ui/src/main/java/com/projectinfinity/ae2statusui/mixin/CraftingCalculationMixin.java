package com.projectinfinity.ae2statusui.mixin;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.stacks.AEKey;
import appeng.crafting.CraftingCalculation;
import appeng.crafting.CraftingPlan;
import com.projectinfinity.ae2statusui.logic.CalcProbe;
import com.projectinfinity.ae2statusui.logic.CalcBoard;
import com.projectinfinity.ae2statusui.server.CalcLog;
import com.projectinfinity.ae2statusui.server.CalcTracker;
import com.projectinfinity.ae2statusui.server.ProbeAccess;
import com.projectinfinity.ae2statusui.server.RequesterWatch;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.util.ArrayList;
import java.util.List;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Times how long the server thread spends on each AE2 crafting calculation and names what it was for, for
 * {@link CalcLog} and the Calculating screen ({@link CalcTracker}): building it (the constructor snapshots the
 * network's whole inventory, on the caller's thread, normally the server thread; timed from
 * CraftingService.beginCraftingCalculation, see CraftingServiceMixin) plus every tick it waits in simulateFor.
 * logCraftingJob runs on AE2's calculator thread just before the calculation is marked done. Injections are optional (require = 0) and never throw.
 * An ME Requester's calculations are also reported to {@link RequesterWatch}, for the Requesters screen.
 */
@Mixin(value = CraftingCalculation.class, remap = false)
public class CraftingCalculationMixin implements ProbeAccess {
    @Shadow(remap = false)
    @Final
    private AEKey output;
    @Shadow(remap = false)
    @Final
    private long requestedAmount;
    @Shadow(remap = false)
    @Final
    ICraftingSimulationRequester simRequester;

    @Unique
    private String ae2statusui$source;
    @Unique
    private String ae2statusui$key;
    @Unique
    private long ae2statusui$start;
    @Unique
    private long ae2statusui$sliceStart;
    @Unique
    private long ae2statusui$serverNanos;
    @Unique
    private int ae2statusui$ticks;
    @Unique
    private boolean ae2statusui$logged;
    @Unique
    private volatile String ae2statusui$result;
    /** Fields start at their defaults: initialisers in a mixin are not reliably applied. True = a real plan. */
    @Unique
    private volatile boolean ae2statusui$planned;
    @Unique
    private volatile List<CalcBoard.Missing<AEKey>> ae2statusui$missing;
    /** Id in CalcTracker; 0 = not tracked. */
    @Unique
    private long ae2statusui$id;
    /** False when the config turns logging off; tracking for the screen goes on regardless. */
    @Unique
    private boolean ae2statusui$log;
    /** What the calculation is planning, for the screen; null if setting up failed. */
    @Unique
    private CalcProbe<AEKey> ae2statusui$probe;
    /** The ME Requester this calculation is for; null for anyone else's. */
    @Unique
    private Object ae2statusui$requester;

    @Override
    public CalcProbe<AEKey> ae2statusui$probe() {
        return ae2statusui$probe;
    }

    @Inject(method = "<init>", at = @At("TAIL"), remap = false, require = 0)
    private void ae2statusui$created(CallbackInfo ci) {
        try {
            long now = System.nanoTime();
            ae2statusui$start = CalcLog.buildStart(simRequester, output, requestedAmount, now);
            ae2statusui$source = CalcLog.source(simRequester);
            ae2statusui$key = output.getId() + " by " + ae2statusui$source;
            ae2statusui$serverNanos = now - ae2statusui$start;
            ae2statusui$probe = new CalcProbe<>(System::nanoTime);
            ae2statusui$id = CalcTracker.started(output, requestedAmount, ae2statusui$source,
                    ae2statusui$source.contains("merequester"), ae2statusui$serverNanos, ae2statusui$probe);
            ae2statusui$log = CalcLog.enabled();
            if (ae2statusui$log) {
                CalcLog.started(ae2statusui$key, ae2statusui$serverNanos);
            }
        } catch (Throwable t) {
            ae2statusui$key = null;
            CalcLog.failed(t);
        }
        try {
            ae2statusui$requester = RequesterWatch.started(simRequester, output);
        } catch (Throwable t) {
            CalcLog.failed(t);
        }
    }

    /** On the thread that runs the calculation: lets the Calculating screen interrupt it. */
    @Inject(method = "run", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$runStart(CallbackInfoReturnable<ICraftingPlan> cir) {
        if (ae2statusui$id != 0) {
            CalcTracker.runStarted(ae2statusui$id, output, requestedAmount, ae2statusui$source,
                    ae2statusui$source.contains("merequester"), ae2statusui$probe);
        }
    }

    /** Each try at planning: the full amount, smaller amounts (craft-less), then the run that lists what's missing. */
    @Inject(method = "runCraftAttempt", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$attempt(boolean simulate, long amount, CallbackInfoReturnable<CraftingPlan> cir) {
        try {
            if (ae2statusui$probe != null) {
                ae2statusui$probe.attempt(simulate, amount);
            }
        } catch (Throwable ignored) {
            // never disturb AE2's planning
        }
    }

    /** Called from run()'s finally block, whether it returned or threw. */
    @Inject(method = "finish", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$runEnd(CallbackInfo ci) {
        if (ae2statusui$id != 0) {
            CalcTracker.runEnded(ae2statusui$id);
        }
    }

    @Inject(method = "simulateFor", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$waitStart(int micros, CallbackInfoReturnable<Boolean> cir) {
        ae2statusui$sliceStart = System.nanoTime();
    }

    @Inject(method = "simulateFor", at = @At("RETURN"), remap = false, require = 0)
    private void ae2statusui$waitEnd(int micros, CallbackInfoReturnable<Boolean> cir) {
        if (ae2statusui$key == null) {
            return;
        }
        try {
            long now = System.nanoTime();
            long spent = now - ae2statusui$sliceStart;
            ae2statusui$serverNanos += spent;
            boolean ticked = cir.getReturnValueZ();
            if (ae2statusui$log) {
                CalcLog.slice(ae2statusui$key, spent);
            }
            CalcTracker.slice(ae2statusui$id, spent, ticked);
            if (ticked) {
                ae2statusui$ticks++;
            } else if (!ae2statusui$logged) {
                // false = already done; AE2 drops the calculation from its tick list after this call.
                ae2statusui$logged = true;
                String result = ae2statusui$result;
                if (result == null) {
                    result = "failed (exception or cancelled)";
                }
                List<CalcBoard.Missing<AEKey>> missing = ae2statusui$missing;
                CalcTracker.finished(ae2statusui$id, result, !ae2statusui$planned,
                        missing != null ? missing : List.of());
                if (ae2statusui$requester != null) {
                    RequesterWatch.finished(ae2statusui$requester, output, ae2statusui$planned, missing);
                }
                if (ae2statusui$log) {
                    CalcLog.finished(output.getId().toString(), requestedAmount, ae2statusui$source,
                            ae2statusui$key, ae2statusui$serverNanos, now - ae2statusui$start, ae2statusui$ticks,
                            result);
                    if (missing != null) {
                        CalcLog.missing(output, requestedAmount, ae2statusui$source, missing);
                    }
                }
            }
        } catch (Throwable t) {
            ae2statusui$key = null;
            CalcLog.failed(t);
        }
    }

    @Inject(method = "logCraftingJob", at = @At("HEAD"), remap = false, require = 0)
    private void ae2statusui$planned(ICraftingPlan plan, CallbackInfo ci) {
        if (ae2statusui$key == null) {
            return;
        }
        try {
            if (plan.simulation()) {
                List<CalcBoard.Missing<AEKey>> missing = new ArrayList<>();
                for (Object2LongMap.Entry<AEKey> e : plan.missingItems()) {
                    missing.add(new CalcBoard.Missing<>(e.getKey(), e.getLongValue()));
                }
                ae2statusui$missing = missing;
                ae2statusui$result = "missing items (" + missing.size() + " kinds)";
            } else {
                ae2statusui$planned = true;
                ae2statusui$result = "plan for " + plan.finalOutput().amount() + ", " + plan.bytes() + " bytes";
            }
        } catch (Throwable t) {
            ae2statusui$result = "plan (unreadable)";
        }
    }
}
