package com.projectinfinity.ae2statusui.server;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingCPU;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.execution.ElapsedTimeTracker;
import appeng.me.cluster.implementations.CraftingCPUCluster;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatusMenu;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.RowClock;
import com.projectinfinity.ae2statusui.mixin.CraftingCpuMenuAccessor;
import com.projectinfinity.ae2statusui.mixin.CraftingStatusMenuAccessor;
import com.projectinfinity.ae2statusui.net.ClockReply;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Change times of every crafting CPU's job, kept on the server so that all rows of all CPUs are timed all the time,
 * and every player sees the same times. AE2's CPU logic (and Advanced AE's) calls {@link #changed} from a listener
 * our mixins add when the logic is created; the reported items are checked once per tick. Server thread only.
 * Advanced AE's logic and time tracker are separate classes with the same public methods, so they are read by
 * reflection.
 */
public final class ServerClocks {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Keyed by the CPU logic object (AE2's or Advanced AE's). */
    private static final Map<Object, RowClock<AEKey>> CLOCKS = new WeakHashMap<>();
    /** Logics with reported items this tick (cleared at the end of every tick). */
    private static final Map<Object, RowClock<AEKey>> DIRTY = new IdentityHashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();
    private static boolean warned;

    private ServerClocks() {
    }

    /**
     * From the CPU logic's change listener. tracker is the running job's time tracker (one object per job), or null
     * when the CPU has no job: AE2 also reports changes while a job is being set up or after it ended.
     */
    public static void changed(Object logic, @Nullable Object tracker, AEKey key) {
        if (tracker == null || key == null) {
            return;
        }
        try {
            RowClock<AEKey> clock = clockFor(logic, tracker, System.currentTimeMillis());
            clock.dirty.add(key);
            DIRTY.put(logic, clock);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
    }

    /** Advanced AE's job time tracker, or null (no job, or the method is not there). */
    @Nullable
    public static Object trackerOf(Object logic) {
        try {
            return method(logic.getClass(), "getElapsedTimeTracker").invoke(logic);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
            return null;
        }
    }

    /** End of every server tick: turn this tick's reports into real changes. */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            flush(System.currentTimeMillis());
        }
    }

    private static void flush(long now) {
        if (DIRTY.isEmpty()) {
            return;
        }
        for (Map.Entry<Object, RowClock<AEKey>> e : DIRTY.entrySet()) {
            Object logic = e.getKey();
            RowClock<AEKey> clock = e.getValue();
            try {
                for (AEKey key : clock.dirty) {
                    clock.observe(key, amount(logic, "getStored", key), amount(logic, "getWaitingFor", key), now);
                }
                clock.remaining(remaining(clock.job), now);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ex) {
                warnOnce(ex);
            }
            clock.dirty.clear();
        }
        DIRTY.clear();
    }

    private static long amount(Object logic, String method, AEKey key) throws ReflectiveOperationException {
        if (logic instanceof CraftingCpuLogic l) {
            return method.equals("getStored") ? l.getStored(key) : l.getWaitingFor(key);
        }
        return (long) method(logic.getClass(), method, AEKey.class).invoke(logic, key);
    }

    @SuppressWarnings("deprecation") // AE2 15.4.11 still has it; Advanced AE's copy has the same name
    private static long remaining(Object tracker) throws ReflectiveOperationException {
        if (tracker instanceof ElapsedTimeTracker t) {
            return t.getRemainingItemCount();
        }
        return (long) method(tracker.getClass(), "getRemainingItemCount").invoke(tracker);
    }

    private static long elapsedMs(Object tracker) throws ReflectiveOperationException {
        long nanos = tracker instanceof ElapsedTimeTracker t ? t.getElapsedTime()
                : (long) method(tracker.getClass(), "getElapsedTime").invoke(tracker);
        return nanos / 1_000_000L;
    }

    private static RowClock<AEKey> clockFor(Object logic, Object tracker, long now)
            throws ReflectiveOperationException {
        RowClock<AEKey> clock = CLOCKS.get(logic);
        if (clock == null || clock.job != tracker) {
            clock = new RowClock<>(tracker, elapsedMs(tracker), now);
            clock.remaining(remaining(tracker), now);
            CLOCKS.put(logic, clock);
        }
        return clock;
    }

    /** Times of every busy CPU on the player's open crafting screen, with per-item times for one of them. */
    @Nullable
    public static ClockReply answer(ServerPlayer player, int containerId, int detailSerial) {
        if (!(player.containerMenu instanceof CraftingCPUMenu menu) || menu.containerId != containerId) {
            return null; // the screen was closed meanwhile
        }
        long now = System.currentTimeMillis();
        flush(now);
        List<ClockReply.Cpu> cpus = new ArrayList<>();
        List<ClockReply.Why> why = new ArrayList<>();
        IGrid grid = menu.getTarget() instanceof IActionHost host && host.getActionableNode() != null
                ? host.getActionableNode().getGrid() : null;
        try {
            if (menu instanceof CraftingStatusMenu status) {
                Map<ICraftingCPU, Integer> serials = ((CraftingStatusMenuAccessor) status).ae2statusui$cpuSerialMap();
                for (Map.Entry<ICraftingCPU, Integer> e : List.copyOf(serials.entrySet())) {
                    ClockReply.Cpu cpu = describe(e.getKey(), e.getValue(), e.getValue() == detailSerial, now);
                    if (cpu != null) {
                        cpus.add(cpu);
                        if (e.getValue() == detailSerial) {
                            why.addAll(PushDiagnosis.of(logicOf(e.getKey()), grid, player.level()));
                        }
                    }
                }
            } else {
                // A crafting CPU block's own screen: one CPU, shown without a serial.
                ICraftingCPU own = ((CraftingCpuMenuAccessor) menu).ae2statusui$cpu();
                ClockReply.Cpu cpu = describe(own, -1, true, now);
                if (cpu != null) {
                    cpus.add(cpu);
                    why.addAll(PushDiagnosis.of(logicOf(own), grid, player.level()));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
        return new ClockReply(containerId, cpus, why);
    }

    @Nullable
    private static ClockReply.Cpu describe(@Nullable ICraftingCPU cpu, int serial, boolean detail, long now)
            throws ReflectiveOperationException {
        if (cpu == null || !cpu.isBusy()) {
            return null;
        }
        Object logic = logicOf(cpu);
        if (logic == null) {
            return null; // a kind of CPU we cannot read
        }
        Object output = logic.getClass().getMethod("getFinalJobOutput").invoke(logic);
        if (!(output instanceof GenericStack job)) {
            return null; // no job right now (the tracker would be a throwaway object)
        }
        Object tracker = logic.getClass().getMethod("getElapsedTimeTracker").invoke(logic);
        if (tracker == null) {
            return null;
        }
        RowClock<AEKey> clock = clockFor(logic, tracker, now);
        List<ClockReply.Item> items = null;
        if (detail) {
            items = new ArrayList<>();
            for (Map.Entry<AEKey, RowClock.Entry> e : clock.entries(now).entrySet()) {
                List<Long> ages = new ArrayList<>(e.getValue().changes.size());
                for (long at : e.getValue().changes) {
                    ages.add(now - at);
                }
                items.add(new ClockReply.Item(e.getKey(), now - e.getValue().lastChangeMs, ages));
            }
            // If the packet has to be cut, the oldest (least interesting) times are the ones left out.
            items.sort(Comparator.comparingLong(ClockReply.Item::sinceChangeMs));
        }
        return new ClockReply.Cpu(serial, job.what(), now - clock.startMs, clock.exactStart,
                now - clock.lastAnyChangeMs(), now - clock.progressChangeMs(), items, false);
    }

    /** AE2's CPU keeps its logic in a public field; Advanced AE's quantum computer does too, under the same name. */
    @Nullable
    private static Object logicOf(ICraftingCPU cpu) throws ReflectiveOperationException {
        if (cpu instanceof CraftingCPUCluster cluster) {
            return cluster.craftingLogic;
        }
        try {
            Field f = cpu.getClass().getField("craftingLogic");
            return f.get(cpu);
        } catch (NoSuchFieldException e) {
            return null;
        }
    }

    /** Public methods of Advanced AE's classes, looked up once (called for every reported item). */
    private static Method method(Class<?> owner, String name, Class<?>... args) throws NoSuchMethodException {
        String id = owner.getName() + "#" + name;
        Method m = METHODS.get(id);
        if (m == null) {
            m = owner.getMethod(name, args);
            METHODS.put(id, m);
        }
        return m;
    }

    private static void warnOnce(Throwable e) {
        if (!warned) {
            warned = true;
            LOGGER.warn("[ae2statusui] could not read a crafting CPU; shared timers may be incomplete", e);
        }
    }
}
