package com.projectinfinity.ae2statusui.client;

import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.client.gui.me.crafting.CraftingCPUScreen;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.menu.me.crafting.CraftingStatus;
import appeng.menu.me.crafting.CraftingStatusEntry;
import appeng.menu.me.crafting.CraftingStatusMenu;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.JobHistory;
import com.projectinfinity.ae2statusui.logic.JobId;
import com.projectinfinity.ae2statusui.logic.JobModel;
import com.projectinfinity.ae2statusui.logic.JobRecord;
import com.projectinfinity.ae2statusui.logic.Row;
import com.projectinfinity.ae2statusui.logic.RowTimes;
import com.projectinfinity.ae2statusui.logic.SelectGate;
import com.projectinfinity.ae2statusui.net.ClockReply;
import com.projectinfinity.ae2statusui.net.ClockRequest;
import com.projectinfinity.ae2statusui.net.Net;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.gui.screens.Screen;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Client state for one opened AE2 crafting menu: the AE2 screen we replaced and a job record per CPU.
 * AE2 only sends the rows of the CPU that is selected, but the CPU list (progress, elapsed) covers every CPU,
 * so job records are looked up by job identity in a client-session-wide history. They survive CPU switches and
 * reopening the screen, and are dropped on disconnect.
 */
public final class Session {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Job history for the whole game session (cleared on disconnect). */
    private static final JobHistory<AEKey> HISTORY = new JobHistory<>();
    private static Session current;

    public final CraftingCPUMenu menu;
    @Nullable
    private final CraftingStatusMenu statusMenu;
    public final Screen original;
    public StatusScreen mine;

    /** Record per CPU serial of this menu (serials are not stable across menus, jobs are). */
    private final Map<Integer, JobRecord<AEKey>> bySerial = new HashMap<>();
    private final JobRecord<AEKey> blockRecord = JobRecord.anonymous(System.currentTimeMillis());
    private final JobRecord<AEKey> emptyRecord = JobRecord.anonymous(System.currentTimeMillis());

    private record Pending(CraftingStatus status, long atMs) {
    }

    /** Status packets that arrived before the CPU list / selection reached us (AE2 sends them first). */
    private final List<Pending> pending = new ArrayList<>();
    /** Drops the previous CPU's packets that arrive after a click on another CPU. */
    private final SelectGate gate = new SelectGate();
    private int packetsSeen;
    private static final long CLOCK_ASK_MS = 1_000;
    private final boolean serverClocks = Net.serverHasClocks();
    private long clocksAskedMs;
    /** Reasons for the rows of one CPU, from the server's latest answer. */
    private final Map<AEKey, ClockReply.Why> why = new HashMap<>();
    private int whySerial;
    private long whyAtMs;
    private static final long WHY_KEEP_MS = 5_000;

    Session(CraftingCPUMenu menu, Screen original) {
        this.menu = menu;
        this.statusMenu = menu instanceof CraftingStatusMenu s ? s : null;
        this.original = original;
    }

    @Nullable
    public static Session current() {
        return current;
    }

    static Session open(CraftingCPUMenu menu, Screen original) {
        current = new Session(menu, original);
        LOGGER.info("[ae2statusui] session opened for menu {} (container id {}), history records: {}",
                menu.getClass().getSimpleName(), menu.containerId, HISTORY.size());
        return current;
    }

    /** Disconnect / world change: drop the session and all cached history. */
    static void reset() {
        current = null;
        HISTORY.clear();
        RequesterState.logout();
    }

    /** Entry from AE2's synced CPU list for this serial, or null. */
    @Nullable
    public CraftingStatusMenu.CraftingCpuListEntry cpuEntry(int serial) {
        if (statusMenu == null) {
            return null;
        }
        for (CraftingStatusMenu.CraftingCpuListEntry e : statusMenu.cpuList.cpus()) {
            if (e.serial() == serial) {
                return e;
            }
        }
        return null;
    }

    private static JobId<AEKey> idOf(CraftingStatusMenu.CraftingCpuListEntry e, long nowMs) {
        GenericStack job = e.currentJob();
        return new JobId<>(job.what(), job.amount(), e.storage(), e.coProcessors(),
                nowMs - e.elapsedTimeNanos() / 1_000_000L);
    }

    /** Record for this CPU's current job; creates a fresh one when a new run of the job started. */
    private JobRecord<AEKey> resolve(int serial, CraftingStatusMenu.CraftingCpuListEntry e, long nowMs) {
        JobRecord<AEKey> have = bySerial.get(serial);
        if (e.currentJob() == null) {
            // Idle: keep showing the last job's rows (finished, greyed) if we have them.
            if (have == null) {
                have = JobRecord.anonymous(nowMs);
                bySerial.put(serial, have);
            }
            return have;
        }
        JobId<AEKey> id = idOf(e, nowMs);
        if (have != null && have.id != null && have.id.sameJob(id)) {
            have.lastTouchedMs = nowMs;
            return have;
        }
        JobRecord<AEKey> rec = HISTORY.find(id, nowMs, runningJobs(nowMs));
        bySerial.put(serial, rec);
        return rec;
    }

    /** Jobs of every busy CPU in the list: their records must not be pruned. */
    private List<JobId<AEKey>> runningJobs(long nowMs) {
        List<JobId<AEKey>> ids = new ArrayList<>();
        if (statusMenu != null) {
            for (CraftingStatusMenu.CraftingCpuListEntry e : statusMenu.cpuList.cpus()) {
                if (e.currentJob() != null) {
                    ids.add(idOf(e, nowMs));
                }
            }
        }
        return ids;
    }

    /** Our screen is about to select another CPU (AE2 switches the client selection at once). */
    public void selectingOtherCpu() {
        gate.selected(System.currentTimeMillis());
        clocksAskedMs = 0; // ask for the new CPU's row times at once
    }

    /** Called from the packet mixin. */
    public void accept(CraftingStatus status) {
        long now = System.currentTimeMillis();
        packetsSeen++;
        if (!gate.accept(status.isFullStatus(), now)) {
            return; // still the previously selected CPU's update
        }
        if (pending.size() >= 64) {
            pending.remove(0);
        }
        pending.add(new Pending(status, now));
        flush(now);
    }

    /**
     * A server with this mod (0.6.1 or later) times every row of every CPU itself, all the time; we ask for those
     * times about once a second while the screen is open: CPU-level times for every busy CPU, row times for the
     * selected one. Every player gets the same times.
     */
    private void askServerTimes(long nowMs) {
        if (!serverClocks || nowMs - clocksAskedMs < CLOCK_ASK_MS) {
            return;
        }
        clocksAskedMs = nowMs;
        int serial = statusMenu != null ? statusMenu.getSelectedCpuSerial() : -1;
        Net.CHANNEL.sendToServer(new ClockRequest(menu.containerId, serial));
    }

    /** From the network thread's queue (client thread). */
    public static void acceptClocks(ClockReply reply) {
        Session s = current;
        if (s != null && s.menu.containerId == reply.containerId()) {
            s.applyClocks(reply, System.currentTimeMillis());
        }
    }

    /** Why the server says this item of this CPU is not being sent; null if it has not said, or said so long ago. */
    @Nullable
    public ClockReply.Why why(int serial, AEKey key, long nowMs) {
        return serial == whySerial && nowMs - whyAtMs < WHY_KEEP_MS ? why.get(key) : null;
    }

    private void applyClocks(ClockReply reply, long nowMs) {
        for (ClockReply.Cpu c : reply.cpus()) {
            if (c.items() != null) { // the CPU we asked about in detail
                why.clear();
                for (ClockReply.Why w : reply.why()) {
                    why.put(w.item(), w);
                }
                whySerial = c.serial();
                whyAtMs = nowMs;
            }
        }
        for (ClockReply.Cpu c : reply.cpus()) {
            JobRecord<AEKey> target;
            if (statusMenu == null) {
                target = blockRecord;
            } else {
                CraftingStatusMenu.CraftingCpuListEntry e = cpuEntry(c.serial());
                if (e == null || e.currentJob() == null || c.job() == null || !c.job().equals(e.currentJob().what())) {
                    continue; // CPU list not synced yet, or the CPU moved on to another job
                }
                target = resolve(c.serial(), e, nowMs);
            }
            Map<AEKey, RowTimes> rows = null;
            if (c.items() != null) {
                rows = new HashMap<>();
                for (ClockReply.Item it : c.items()) {
                    List<Long> times = new ArrayList<>(it.changeAges().size());
                    for (long age : it.changeAges()) {
                        times.add(nowMs - age);
                    }
                    rows.put(it.key(), new RowTimes(nowMs - it.sinceChangeMs(), times));
                }
            }
            target.applyServerTimes(nowMs - c.sinceStartMs(), c.exactStart(), nowMs - c.sinceAnyChangeMs(),
                    nowMs - c.sinceProgressMs(), rows, c.truncated(), nowMs);
        }
    }

    /** Per-frame upkeep: resolve queued packets and track progress of every CPU in the list. */
    public void tick(long nowMs) {
        flush(nowMs);
        askServerTimes(nowMs);
        if (statusMenu != null) {
            for (CraftingStatusMenu.CraftingCpuListEntry e : statusMenu.cpuList.cpus()) {
                if (e.currentJob() != null) {
                    resolve(e.serial(), e, nowMs).observeProgress(e.progress(), e.elapsedTimeNanos(), nowMs);
                }
            }
        }
    }

    private void flush(long nowMs) {
        while (!pending.isEmpty()) {
            Pending p = pending.get(0);
            JobRecord<AEKey> target;
            if (statusMenu == null) {
                target = blockRecord;
            } else {
                int serial = statusMenu.getSelectedCpuSerial();
                CraftingStatusMenu.CraftingCpuListEntry e = serial == -1 ? null : cpuEntry(serial);
                if (e == null) {
                    return; // selection or CPU list not synced yet: keep the packet queued
                }
                target = resolve(serial, e, nowMs);
            }
            pending.remove(0);
            apply(target, p.status(), p.atMs());
        }
    }

    private void apply(JobRecord<AEKey> target, CraftingStatus status, long atMs) {
        List<JobModel.Update<AEKey>> updates = new ArrayList<>(status.getEntries().size());
        for (CraftingStatusEntry e : status.getEntries()) {
            updates.add(new JobModel.Update<>(e.getSerial(), e.getWhat(), e.getStoredAmount(),
                    e.getActiveAmount(), e.getPendingAmount(), e.isDeleted()));
        }
        target.applyStatus(status.isFullStatus(), status.getElapsedTime(), status.getRemainingItemCount(),
                status.getStartItemCount(), updates, atMs);
        if (status.isFullStatus()) {
            LOGGER.info("[ae2statusui] full status: {} entries, record rows now {} (packets seen {})",
                    updates.size(), target.model.rows().size(), packetsSeen);
        }
    }

    /** Record shown for the selected CPU (an empty one if nothing is selected / known). */
    public JobRecord<AEKey> view() {
        if (statusMenu == null) {
            return blockRecord;
        }
        int serial = statusMenu.getSelectedCpuSerial();
        CraftingStatusMenu.CraftingCpuListEntry e = cpuEntry(serial);
        if (e == null || e.currentJob() == null) {
            return emptyRecord; // the CPU is gone or idle: its finished job's rows are not shown
        }
        JobRecord<AEKey> r = bySerial.get(serial);
        return r != null ? r : emptyRecord;
    }

    /** CPU-level record (progress tracking) for a CPU entry that is crafting, else null. */
    @Nullable
    public JobRecord<AEKey> cpuRecord(int serial) {
        return bySerial.get(serial);
    }

    /** Milliseconds since the last status packet reached the selected job's record (0 if none yet). */
    public long lastPacketAgeMs(long nowMs) {
        JobRecord<AEKey> r = view();
        return r.lastPacketMs == 0 ? 0 : nowMs - r.lastPacketMs;
    }

    /**
     * Gives the original AE2 screen our full merged state before it is shown, because it only gets
     * incremental packets and would otherwise be missing everything that arrived while we were on screen.
     */
    public void primeOriginal() {
        if (!(original instanceof CraftingCPUScreen<?> cpuScreen)) {
            return;
        }
        JobRecord<AEKey> rec = view();
        List<CraftingStatusEntry> entries = new ArrayList<>();
        for (Row<AEKey> r : rec.model.rows()) {
            if (!r.finished) {
                entries.add(new CraftingStatusEntry(r.serial, r.key, r.stored, r.active, r.pending));
            }
        }
        cpuScreen.postUpdate(new CraftingStatus(true, rec.elapsedNanos, rec.remainingItems, rec.startItems, entries));
    }
}
