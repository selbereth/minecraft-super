package com.projectinfinity.ae2statusui.server;

import appeng.api.config.Actionable;
import appeng.api.crafting.IPatternDetails;
import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingLink;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.me.service.CraftingService;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.CraftProfile;
import com.projectinfinity.ae2statusui.logic.ProfileJob;
import com.projectinfinity.ae2statusui.mixin.CraftingCpuLogicAccessor;
import com.projectinfinity.ae2statusui.net.ClockReply;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.world.level.Level;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * The craft profile: watches every AE2 and Advanced AE crafting job on the server and keeps
 * logs/ae2statusui-profile-YYYY-MM-DD.json (see {@link CraftProfile}) for a later analysis of which crafts are slow.
 * Fed by the CPU logic mixins. Server thread only; nothing here may throw into AE2.
 */
public final class ProfileRecorder {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int SAMPLE_TICKS = 20;
    private static final long WRITE_MS = 60_000;
    /** At most one diagnosis in this time per job; all jobs together are also held to about 1% of the thread. */
    private static final long DIAGNOSE_MS = 5_000;
    private static final long FIRST_DIAGNOSE_MS = 1_000;
    private static final long FORGET_MS = 60 * 60_000;
    private static final long RUNNING_MS = 5 * 60_000;
    private static final int KEEP_DAYS = 14;
    private static final int MAX_PENDING = 512;
    private static final Pattern FILE = Pattern.compile("ae2statusui-profile-(\\d{4}-\\d\\d-\\d\\d)\\.json(\\.bad|\\.tmp)?");

    /** A tracked job, by its crafting id (not its object: a reformed CPU reads the same job into a new one). */
    private static final class Tracked {
        final ProfileJob job;
        final Object logic;
        long nextSampleTick;
        /** When it was last diagnosed; a new job starts so that it is due a second from now, after its first pushes. */
        long diagnosedMs;
        boolean active;
        boolean patternsRead;

        Tracked(ProfileJob job, Object logic, long now) {
            this.job = job;
            this.logic = logic;
            this.diagnosedMs = now + FIRST_DIAGNOSE_MS - DIAGNOSE_MS;
        }
    }

    private static final Map<UUID, Tracked> JOBS = new HashMap<>();
    private static final Map<AEKey, String> NAMES = new HashMap<>();
    private static final Map<String, Method> METHODS = new HashMap<>();
    private static CraftProfile day;
    private static long tick;
    private static long lastWriteMs;
    private static long nextDiagnoseMs;
    private static boolean warned;

    private ProfileRecorder() {
    }

    /** Start of every CPU tick; does something about once a second per job. */
    public static void tick(Object logic) {
        try {
            if (!hasJob(logic)) {
                return;
            }
            ICraftingLink link = link(logic);
            if (link == null) {
                return;
            }
            Tracked t = JOBS.get(link.getCraftingID());
            if (t != null && tick < t.nextSampleTick) {
                return;
            }
            long start = System.nanoTime();
            long now = System.currentTimeMillis();
            CraftProfile today = today();
            if (t == null) {
                t = track(logic, link, now);
                if (t == null) {
                    return;
                }
            }
            t.nextSampleTick = tick + SAMPLE_TICKS;
            sample(logic, t, today, now);
            today.profiler.samples++;
            charge(start);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
    }

    /** An item arriving at a CPU for real, before the CPU takes it. */
    public static void insert(Object logic, AEKey what, long amount, Actionable type) {
        try {
            if (type != Actionable.MODULATE || what == null || !hasJob(logic)) {
                return;
            }
            long accepted = Math.min(amount, waitingFor(logic, what));
            if (accepted <= 0) {
                return;
            }
            long start = System.nanoTime();
            ICraftingLink link = link(logic);
            if (link == null) {
                return;
            }
            Tracked t = JOBS.get(link.getCraftingID());
            if (t == null) {
                t = track(logic, link, System.currentTimeMillis());
            }
            if (t != null) {
                current().returned(t.job, name(what), accepted);
                charge(start);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
    }

    /** A job ending, before the CPU drops it. */
    public static void finish(Object logic, boolean success) {
        try {
            ICraftingLink link = hasJob(logic) ? link(logic) : null;
            Tracked t = link == null ? null : JOBS.remove(link.getCraftingID());
            if (t != null) {
                long start = System.nanoTime();
                current().finished(t.job, success, out(logic), System.currentTimeMillis(), time());
                charge(start);
            }
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        tick++;
        try {
            diagnoseNext();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
        }
        if (day != null && tick % SAMPLE_TICKS == 0 && System.currentTimeMillis() - lastWriteMs >= WRITE_MS) {
            try {
                long now = System.currentTimeMillis();
                // A CPU that was broken apart never finishes its job.
                JOBS.values().removeIf(t -> now - t.job.lastSampleMs > FORGET_MS);
                today();
                write();
            } catch (RuntimeException | LinkageError e) {
                warnOnce(e);
            }
        }
    }

    public static void onServerStopping(ServerStoppingEvent event) {
        try {
            if (day != null) {
                write();
            }
        } catch (RuntimeException | LinkageError e) {
            warnOnce(e);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        day = null;
        JOBS.clear();
        NAMES.clear();
        nextDiagnoseMs = 0;
    }

    @Nullable
    private static Tracked track(Object logic, ICraftingLink link, long now) throws ReflectiveOperationException {
        Object output = logic instanceof CraftingCpuLogic l ? l.getFinalJobOutput() : call(logic, "getFinalJobOutput");
        if (!(output instanceof GenericStack stack)) {
            return null;
        }
        current();
        ProfileJob job = new ProfileJob(name(stack.what()), stack.amount(), link.isStandalone(), now);
        Tracked t = new Tracked(job, logic, now);
        JOBS.put(link.getCraftingID(), t);
        return t;
    }

    private static void sample(Object logic, Tracked t, CraftProfile today, long now)
            throws ReflectiveOperationException {
        Object cpu = cpu(logic);
        if (cpu == null) {
            return;
        }
        boolean active = (Boolean) call(cpu, "isActive") && !suspended(logic);
        IGrid grid = (IGrid) call(cpu, "getGrid");

        t.active = active;
        Set<String> out = out(logic);

        Set<String> pending = new HashSet<>();
        if (PushDiagnosis.jobOf(logic) instanceof RecipeHolder job) {
            // The first sample comes before the CPU's first push, so every pattern is still there.
            if (!t.patternsRead && grid != null && grid.getCraftingService() instanceof CraftingService service) {
                t.patternsRead = true;
                readPatterns(t.job, job, service, today);
            }
            for (IPatternDetails pattern : job.ae2statusui$pending()) {
                if (pending.size() >= MAX_PENDING) {
                    break;
                }
                for (GenericStack s : pattern.getOutputs()) {
                    if (s != null) {
                        pending.add(name(s.what()));
                    }
                }
            }
        }
        today.sample(t.job, out, pending, active, now);
    }

    @Nullable
    private static Object cpu(Object logic) throws ReflectiveOperationException {
        return logic instanceof CraftingCpuLogic
                ? ((CraftingCpuLogicAccessor) logic).ae2statusui$cluster()
                : PushDiagnosis.field(logic, "cpu");
    }

    /** The items the job is waiting to get back from machines. */
    private static Set<String> out(Object logic) throws ReflectiveOperationException {
        Set<AEKey> waiting = new HashSet<>();
        if (logic instanceof CraftingCpuLogic l) {
            l.getAllWaitingFor(waiting);
        } else {
            method(logic.getClass(), "getAllWaitingFor", Set.class).invoke(logic, waiting);
        }
        Set<String> out = new HashSet<>();
        for (AEKey key : waiting) {
            if (waitingFor(logic, key) > 0) {
                out.add(name(key));
            }
        }
        return out;
    }

    private static void readPatterns(ProfileJob job, RecipeHolder holder, CraftingService service,
                                     CraftProfile today) {
        Map<IPatternDetails, String> machines = PushDiagnosis.machines(holder.ae2statusui$pending(), service);
        for (IPatternDetails pattern : holder.ae2statusui$pending()) {
            try {
                Map<String, Long> in = new LinkedHashMap<>();
                Set<String> containers = new HashSet<>();
                for (IPatternDetails.IInput input : pattern.getInputs()) {
                    GenericStack[] possible = input.getPossibleInputs();
                    if (possible.length == 0) {
                        continue;
                    }
                    in.merge(name(possible[0].what()), possible[0].amount() * input.getMultiplier(), Long::sum);
                    for (int i = 0; i < Math.min(possible.length, JobRecipes.MAX_ALTERNATIVES); i++) {
                        AEKey back = input.getRemainingKey(possible[i].what());
                        if (back != null) {
                            containers.add(name(back));
                        }
                    }
                }
                Map<String, Long> out = new LinkedHashMap<>();
                for (GenericStack s : pattern.getOutputs()) {
                    if (s != null) {
                        out.merge(name(s.what()), s.amount(), Long::sum);
                    }
                }
                int providers = 0;
                for (ICraftingProvider ignored : service.getProviders(pattern)) {
                    if (++providers >= 32) {
                        break;
                    }
                }
                job.pattern(in, out, containers, providers, machines.get(pattern));
                out.keySet().forEach(id -> today.involve(job, id));
            } catch (RuntimeException | LinkageError e) {
                warnOnce(e); // one odd pattern must not hide the others
            }
        }
    }

    /**
     * Diagnoses the running job that has waited longest for it, so that every job gets a turn. {@link PushDiagnosis}
     * goes over every pending pattern, so it is timed and held back accordingly.
     */
    private static void diagnoseNext() throws ReflectiveOperationException {
        long now = System.currentTimeMillis();
        if (now < nextDiagnoseMs) {
            return;
        }
        UUID id = null;
        Tracked next = null;
        for (Map.Entry<UUID, Tracked> e : JOBS.entrySet()) {
            Tracked t = e.getValue();
            if (t.active && now - t.diagnosedMs >= DIAGNOSE_MS && now - t.job.lastSampleMs < CraftProfile.MAX_STEP_MS
                    && (next == null || t.diagnosedMs < next.diagnosedMs)) {
                id = e.getKey();
                next = t;
            }
        }
        if (next == null) {
            return;
        }
        next.diagnosedMs = now;
        Object logic = next.logic;
        Object cpu = cpu(logic);
        ICraftingLink link = hasJob(logic) ? link(logic) : null;
        if (cpu == null || link == null || !link.getCraftingID().equals(id)) {
            return;
        }
        long start = System.nanoTime();
        List<ClockReply.Why> whys =
                PushDiagnosis.of(logic, (IGrid) call(cpu, "getGrid"), (Level) call(cpu, "getLevel"));
        next.job.clearVerdicts();
        for (ClockReply.Why why : whys) {
            next.job.verdict(name(why.item()), why.why(), why.other() == null ? null : name(why.other()));
        }
        double ms = (System.nanoTime() - start) / 1e6;
        nextDiagnoseMs = System.currentTimeMillis() + Math.max(100, (long) (ms * 100));
        CraftProfile today = current();
        today.profiler.diagnoses++;
        today.profiler.diagnosisMs += ms;
        today.profiler.diagnosisMaxMs = Math.max(today.profiler.diagnosisMaxMs, ms);
        charge(start);
    }

    /** AE2 Crafting Time can suspend a job; it adds this method to AE2's CPU logic. */
    private static boolean suspended(Object logic) {
        try {
            return (Boolean) call(logic, "ae2craftingtime$suspended");
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    private static boolean hasJob(Object logic) throws ReflectiveOperationException {
        return logic instanceof CraftingCpuLogic l ? l.hasJob() : (Boolean) call(logic, "hasJob");
    }

    @Nullable
    private static ICraftingLink link(Object logic) throws ReflectiveOperationException {
        return logic instanceof CraftingCpuLogic l ? l.getLastLink() : (ICraftingLink) call(logic, "getLastLink");
    }

    private static long waitingFor(Object logic, AEKey key) throws ReflectiveOperationException {
        long waiting = logic instanceof CraftingCpuLogic l ? l.getWaitingFor(key)
                : (Long) method(logic.getClass(), "getWaitingFor", AEKey.class).invoke(logic, key);
        if (waiting <= 0) {
            return 0; // most inserts into the network: not this job's
        }
        try {
            // ExtendedAE Plus also counts ingredients a player is to add by hand; no machine will return those.
            waiting -= (Long) method(logic.getClass(), "eap$getManualWaitingAmount", AEKey.class).invoke(logic, key);
        } catch (NoSuchMethodException e) {
            // ExtendedAE Plus is not installed
        }
        return waiting;
    }

    private static Object call(Object target, String name) throws ReflectiveOperationException {
        return method(target.getClass(), name).invoke(target);
    }

    /** Public methods, looked up once (a missing one is remembered too). */
    private static Method method(Class<?> owner, String name, Class<?>... args) throws NoSuchMethodException {
        String id = owner.getName() + "#" + name;
        if (!METHODS.containsKey(id)) {
            Method found = null;
            try {
                found = owner.getMethod(name, args);
            } catch (NoSuchMethodException e) {
                // remembered as null
            }
            METHODS.put(id, found);
        }
        Method m = METHODS.get(id);
        if (m == null) {
            throw new NoSuchMethodException(id);
        }
        return m;
    }

    /** The item's id; variants told apart by NBT get a short hash, other kinds of key their type. */
    private static String name(AEKey key) {
        String name = NAMES.get(key);
        if (name == null) {
            name = key.getId().toString();
            if (!key.equals(key.dropSecondary())) {
                name += "#" + Integer.toHexString(key.toTag().toString().hashCode());
            }
            if (!(key instanceof AEItemKey)) {
                name += " [" + key.getType().getId() + "]";
            }
            if (NAMES.size() >= 20_000) {
                NAMES.clear();
            }
            NAMES.put(key, name);
        }
        return name;
    }

    private static void charge(long startNanos) {
        if (day != null) {
            double ms = (System.nanoTime() - startNanos) / 1e6;
            day.profiler.totalMs += ms;
            day.profiler.maxMs = Math.max(day.profiler.maxMs, ms);
        }
    }

    /** The day being counted, without looking at the date (for the frequent calls). */
    private static CraftProfile current() {
        return day != null ? day : today();
    }

    /** Moves on to a new day's file when the date changes, and picks up today's file after a restart. */
    private static CraftProfile today() {
        String date = LocalDate.now().toString();
        if (day != null && day.date.equals(date)) {
            return day;
        }
        if (day != null) {
            write();
        }
        lastWriteMs = System.currentTimeMillis();
        day = load(date);
        deleteOld();
        return day;
    }

    private static Path file(String date) {
        return FMLPaths.GAMEDIR.get().resolve("logs").resolve("ae2statusui-profile-" + date + ".json");
    }

    private static CraftProfile load(String date) {
        Path file = file(date);
        if (Files.exists(file)) {
            try {
                CraftProfile p = CraftProfile.fromJson(Files.readString(file, StandardCharsets.UTF_8));
                p.date = date;
                return p;
            } catch (IOException | RuntimeException e) {
                LOGGER.warn("[ae2statusui] could not read {}; keeping it as .bad and starting again", file, e);
                try {
                    Files.move(file, file.resolveSibling(file.getFileName() + ".bad"),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // the next write replaces it
                }
            }
        }
        return new CraftProfile(date);
    }

    private static void write() {
        long start = System.nanoTime();
        long now = System.currentTimeMillis();
        lastWriteMs = now;
        List<CraftProfile.SlowJob> running = new ArrayList<>();
        for (Tracked t : JOBS.values()) {
            if (now - t.job.lastSampleMs < RUNNING_MS) {
                running.add(CraftProfile.describe(t.job, "running", now, time()));
            }
        }
        Path file = file(day.date);
        Path temp = file.resolveSibling(file.getFileName() + ".tmp");
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(temp, day.toJson(running), StandardCharsets.UTF_8);
            try {
                Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            warnOnce(e);
        }
        day.profiler.writes++;
        day.profiler.writeMaxMs = Math.max(day.profiler.writeMaxMs, (System.nanoTime() - start) / 1e6);
        charge(start);
    }

    private static void deleteOld() {
        Path logs = file("x").getParent();
        LocalDate oldest = LocalDate.now().minus(KEEP_DAYS - 1, ChronoUnit.DAYS);
        if (!Files.isDirectory(logs)) {
            return;
        }
        try (Stream<Path> files = Files.list(logs)) {
            for (Path p : files.toList()) {
                Matcher m = FILE.matcher(p.getFileName().toString());
                if (m.matches() && LocalDate.parse(m.group(1)).isBefore(oldest)) {
                    Files.delete(p);
                }
            }
        } catch (IOException | DateTimeParseException e) {
            warnOnce(e);
        }
    }

    private static String time() {
        return LocalTime.now().truncatedTo(ChronoUnit.SECONDS).toString();
    }

    private static void warnOnce(Throwable e) {
        if (!warned) {
            warned = true;
            LOGGER.warn("[ae2statusui] the craft profile failed (logged once); crafting is not affected", e);
        }
    }
}
