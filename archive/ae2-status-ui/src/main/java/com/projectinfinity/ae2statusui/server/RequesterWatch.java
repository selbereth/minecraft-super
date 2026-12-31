package com.projectinfinity.ae2statusui.server;

import appeng.api.networking.crafting.ICraftingPlan;
import appeng.api.networking.crafting.ICraftingRequester;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.crafting.ICraftingSubmitResult;
import appeng.api.networking.crafting.UnsuitableCpus;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.CalcBoard;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import com.projectinfinity.ae2statusui.net.RequesterList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * What ME Requester throws away: when a request's calculation started, what it was missing and why AE2 refused its
 * job. Fed by CraftingCalculationMixin and MeRequesterPlanStateMixin, kept per requester and item. Server thread only:
 * requesters plan and submit there. Uses no ME Requester types, so it is safe without that mod.
 */
public final class RequesterWatch {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String REQUESTER_CLASS = "com.almostreliable.merequester.requester.RequesterBlockEntity";

    private static final class Entry {
        /** 0 = no calculation running. */
        long calcStart;
        long missingAt;
        List<RequesterList.Missing> missing = List.of();
        long submitAt;
        RequesterStatus.Submit submit = RequesterStatus.Submit.NONE;
    }

    private static final Map<Object, Map<AEKey, Entry>> REQUESTERS = new WeakHashMap<>();
    private static boolean failureLogged;

    /** Only the records still fresh enough to show. */
    public record Info(long calcMs, List<RequesterList.Missing> missing, RequesterStatus.Submit submit) {
    }

    private RequesterWatch() {
    }

    /**
     * A calculation was built. Returns the ME Requester it is for, or null for anyone else's. Others may be built off
     * the server thread, so nothing is stored for them.
     */
    @Nullable
    public static Object started(ICraftingSimulationRequester simRequester, AEKey what) {
        IActionSource source = simRequester.getActionSource();
        Object machine = source == null ? null : source.machine().orElse(null);
        if (machine == null || !machine.getClass().getName().equals(REQUESTER_CLASS)) {
            return null;
        }
        entry(machine, what).calcStart = System.currentTimeMillis();
        return machine;
    }

    /**
     * That calculation is done.
     *
     * @param planned it made a plan that can be submitted
     * @param missing what it lacked, null if it failed some other way
     */
    public static void finished(Object requester, AEKey what, boolean planned,
                                @Nullable List<CalcBoard.Missing<AEKey>> missing) {
        Entry entry = entry(requester, what);
        entry.calcStart = 0;
        if (planned) {
            entry.missing = List.of();
        } else if (missing != null) {
            entry.missing = missing.stream()
                    .sorted((a, b) -> Long.compare(b.amount(), a.amount()))
                    .limit(RequesterList.MAX_MISSING)
                    .map(m -> new RequesterList.Missing(m.key(), m.amount()))
                    .toList();
            entry.missingAt = System.currentTimeMillis();
        }
    }

    /** A requester handed a plan to AE2. Never throws: it runs inside the requester's tick. */
    public static void submitted(ICraftingRequester requester, ICraftingPlan plan, ICraftingSubmitResult result) {
        try {
            note(requester, plan.finalOutput().what(), result);
        } catch (RuntimeException | LinkageError e) {
            if (!failureLogged) {
                failureLogged = true;
                LOGGER.warn("[ae2statusui] could not note a requester's job submit; AE2 is not affected", e);
            }
        }
    }

    static void note(Object requester, AEKey what, ICraftingSubmitResult result) {
        Entry entry = entry(requester, what);
        entry.submit = reason(result);
        entry.submitAt = System.currentTimeMillis();
        if (result.successful()) {
            entry.missing = List.of();
        }
    }

    /** NONE for a success and for refusals that are not about CPUs. */
    private static RequesterStatus.Submit reason(ICraftingSubmitResult result) {
        if (result.successful()) {
            return RequesterStatus.Submit.NONE;
        }
        return switch (result.errorCode()) {
            case NO_CPU_FOUND, CPU_BUSY, CPU_OFFLINE -> RequesterStatus.Submit.NO_CPU;
            case CPU_TOO_SMALL -> RequesterStatus.Submit.CPU_TOO_SMALL;
            // A busy CPU was not checked for size, so "too small" only when none was busy.
            case NO_SUITABLE_CPU_FOUND -> result.errorDetail() instanceof UnsuitableCpus cpus && cpus.busy() == 0
                    && cpus.tooSmall() > 0 ? RequesterStatus.Submit.CPU_TOO_SMALL : RequesterStatus.Submit.NO_CPU;
            default -> RequesterStatus.Submit.NONE;
        };
    }

    public static Info info(Object requester, AEKey what, long now) {
        Map<AEKey, Entry> items = REQUESTERS.get(requester);
        Entry entry = items == null ? null : items.get(what);
        if (entry == null) {
            return new Info(0, List.of(), RequesterStatus.Submit.NONE);
        }
        return new Info(entry.calcStart == 0 ? 0 : Math.max(0, now - entry.calcStart),
                now - entry.missingAt < RequesterStatus.MISSING_FRESH_MS ? entry.missing : List.of(),
                now - entry.submitAt < RequesterStatus.SUBMIT_FRESH_MS ? entry.submit : RequesterStatus.Submit.NONE);
    }

    /** Forgets everything when the server stops (a single-player world closing keeps the same JVM). */
    public static void onServerStopped(ServerStoppedEvent event) {
        REQUESTERS.clear();
    }

    private static Entry entry(Object requester, AEKey what) {
        return REQUESTERS.computeIfAbsent(requester, r -> new HashMap<>()).computeIfAbsent(what, k -> new Entry());
    }
}
