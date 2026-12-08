package com.projectinfinity.ae2statusui.server;

import appeng.api.stacks.AEKey;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.CalcBoard;
import com.projectinfinity.ae2statusui.logic.CalcProbe;
import com.projectinfinity.ae2statusui.net.CalcListReply;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Every AE2 crafting calculation running on this server, and the ones that ended recently, for the Calculating
 * screen; and cancelling one. Fed by CraftingCalculationMixin. Only operators may read or cancel (see
 * {@link #allowed}).
 * <p>
 * Cancelling interrupts the thread running the calculation, never its Future: AE2's interfaces and export buses
 * (MultiCraftingTracker) call get() on a done Future and crash the server on the CancellationException a
 * cancelled one throws. An interrupted calculation fails the normal way (ExecutionException), which every
 * caller handles.
 * <p>
 * A calculation is listed only once a thread runs it. NeoECO builds an AE2 calculation for every job it plans
 * on its own computation clusters but runs it only if its own planner fails, and nothing here can stop
 * NeoECO's planner; so a calculation nobody has run yet is kept out of sight and can't be cancelled.
 * <p>
 * Waits are counted in server ticks, not wall time, so one long tick can't make a calculation look abandoned.
 */
public final class CalcTracker {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Permission level needed to see and cancel calculations: 2, the level of /op's game-master commands. */
    public static final int PERMISSION = 2;
    /** Ticks a calculation may wait, after run() returned, for the server thread to take its last step. */
    private static final long DONE_GRACE_TICKS = 200;
    /** Ticks after which a calculation built but never run is forgotten (it is rebuilt if it starts later). */
    private static final long NEVER_RUN_TICKS = 1200;
    /** At most this many running calculations are sent to a screen. */
    private static final int MAX_LIVE_SENT = 100;
    private static final long PRUNE_EVERY_TICKS = 100;

    private static final CalcBoard<AEKey> BOARD = new CalcBoard<>();
    private static final AtomicLong NEXT_ID = new AtomicLong(1);
    private static final Map<Long, Handle> HANDLES = new HashMap<>();
    /** Server ticks counted since start; read on calculator threads. */
    private static volatile long tick;

    private static final class Handle {
        final long createdTick;
        /** A thread has entered run(). */
        boolean started;
        /** The thread inside run(), while it is there. */
        @Nullable
        Thread thread;
        boolean returned;
        long returnedTick;
        @Nullable
        String cancelledBy;
        /** What it is planning; written by its own thread. */
        @Nullable
        final CalcProbe<AEKey> probe;

        Handle(long createdTick, @Nullable CalcProbe<AEKey> probe) {
            this.createdTick = createdTick;
            this.probe = probe;
        }
    }

    private CalcTracker() {
    }

    public static boolean allowed(ServerPlayer player) {
        return player.hasPermissions(PERMISSION);
    }

    /** A new calculation (from its constructor). Returns its id. */
    public static synchronized long started(AEKey key, long amount, String source, boolean requester,
                                            long buildNanos, @Nullable CalcProbe<AEKey> probe) {
        long id = NEXT_ID.getAndIncrement();
        BOARD.start(id, key, amount, source, requester, System.currentTimeMillis(), buildNanos);
        HANDLES.put(id, new Handle(tick, probe));
        return id;
    }

    /**
     * The current thread starts running the calculation (start of CraftingCalculation.run). The arguments
     * re-create the entry if it was forgotten because the calculation waited long to start.
     */
    public static synchronized void runStarted(long id, AEKey key, long amount, String source, boolean requester,
                                               @Nullable CalcProbe<AEKey> probe) {
        Handle h = HANDLES.get(id);
        if (h == null) {
            h = new Handle(tick, probe);
            HANDLES.put(id, h);
            BOARD.start(id, key, amount, source, requester, System.currentTimeMillis(), 0);
        }
        h.started = true;
        h.thread = Thread.currentThread();
    }

    /**
     * The current thread leaves run() (CraftingCalculation.finish, in its finally block). After this the thread
     * may run other work, so it is never interrupted again; an interrupt that arrived too late is cleared.
     */
    public static synchronized void runEnded(long id) {
        Handle h = HANDLES.get(id);
        if (h == null) {
            return;
        }
        h.thread = null;
        h.returned = true;
        h.returnedTick = tick;
        if (h.cancelledBy != null) {
            Thread.interrupted();
        }
    }

    public static synchronized void slice(long id, long nanos, boolean ticked) {
        BOARD.slice(id, System.currentTimeMillis(), nanos, ticked);
    }

    public static synchronized void finished(long id, String result, boolean failed,
                                             List<CalcBoard.Missing<AEKey>> missing) {
        Handle h = HANDLES.remove(id);
        if (h != null && h.cancelledBy != null && failed) {
            result = "cancelled by " + h.cancelledBy; // else it finished before it noticed: keep its result
        }
        BOARD.finish(id, System.currentTimeMillis(), result, failed, missing);
    }

    /**
     * Cancels a running calculation: its thread is interrupted and stops at its next pause, as when AE2 itself
     * cancels one. Returns a message for the player.
     */
    public static synchronized String cancel(ServerPlayer player, long id) {
        Handle h = HANDLES.get(id);
        if (h == null || h.returned || !BOARD.isLive(id)) {
            return "That calculation has already ended.";
        }
        if (h.cancelledBy != null) {
            return "That calculation is already being cancelled.";
        }
        if (h.thread == null) {
            return "That calculation hasn't started; it can't be cancelled.";
        }
        h.cancelledBy = player.getGameProfile().getName();
        h.thread.interrupt();
        CalcBoard.Live<AEKey> l = BOARD.live().stream().filter(x -> x.id == id).findFirst().orElse(null);
        if (l != null) {
            LOGGER.info("[AE2 calc] {} cancelled the calculation {} x{} by {}", h.cancelledBy, l.key.getId(),
                    l.amount, l.source);
        }
        return "Cancelled.";
    }

    /** What the Calculating screen shows. */
    public static synchronized CalcListReply snapshot() {
        long now = System.currentTimeMillis();
        prune();
        List<CalcListReply.Running> running = new ArrayList<>();
        List<CalcListReply.Probe> probes = new ArrayList<>();
        int total = 0;
        for (CalcBoard.Live<AEKey> l : BOARD.live()) {
            Handle h = HANDLES.get(l.id);
            if (h == null || !h.started) {
                continue;
            }
            total++;
            if (running.size() < MAX_LIVE_SENT) {
                boolean cancellable = h.thread != null && h.cancelledBy == null;
                running.add(new CalcListReply.Running(l.id, l.key, l.amount, l.source, l.requester,
                        now - l.startMs, l.serverNanos / 1_000_000L, l.ticks, cancellable));
                CalcProbe.View<AEKey> v = h.probe != null ? h.probe.view() : null;
                if (v != null) {
                    probes.add(new CalcListReply.Probe(l.id, v.attempt(), v.attemptAmount(), v.listingMissing(),
                            v.steps(), v.hot().stream().map(x -> new CalcListReply.Hot(x.key(), x.requests(),
                            x.crafts(), x.patterns())).toList()));
                }
            }
        }
        List<CalcListReply.Done> done = new ArrayList<>();
        for (CalcBoard.Ended<AEKey> e : BOARD.ended()) {
            List<CalcListReply.Item> missing = e.missing().stream()
                    .map(m -> new CalcListReply.Item(m.key(), m.amount())).toList();
            done.add(new CalcListReply.Done(e.id(), e.key(), e.amount(), e.source(), now - e.endMs(),
                    e.endMs() - e.startMs(), e.serverNanos() / 1_000_000L, e.result(), e.failed(), missing));
        }
        return new CalcListReply(true, BOARD.recentShare(now), running, done, "", total, probes);
    }

    /** Every server tick: counts it, and prunes now and then so nothing piles up while no one looks. */
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        long t = ++tick;
        if (t % PRUNE_EVERY_TICKS == 0) {
            synchronized (CalcTracker.class) {
                prune();
            }
        }
    }

    /** Forgets everything when the server stops (a single-player world closing keeps the same JVM). */
    public static synchronized void onServerStopped(ServerStoppedEvent event) {
        BOARD.clear();
        HANDLES.clear();
    }

    /**
     * Ends calculations AE2 will not finish for us: run() returned but the server thread never took the last step
     * (its level unloaded); and forgets those built but never run. A calculation whose thread is still inside
     * run() stays listed however long it waits: it is still holding a thread, and Cancel frees it.
     */
    private static void prune() {
        for (Map.Entry<Long, Handle> e : new ArrayList<>(HANDLES.entrySet())) {
            Handle h = e.getValue();
            if (h.returned && tick - h.returnedTick > DONE_GRACE_TICKS) {
                finished(e.getKey(), "ended (last step not seen)", true, List.of());
            } else if (!h.started && tick - h.createdTick > NEVER_RUN_TICKS) {
                HANDLES.remove(e.getKey());
                BOARD.drop(e.getKey());
            }
        }
    }
}
