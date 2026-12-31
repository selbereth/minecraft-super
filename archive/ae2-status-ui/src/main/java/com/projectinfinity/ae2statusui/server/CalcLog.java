package com.projectinfinity.ae2statusui.server;

import appeng.api.networking.IGridNode;
import appeng.api.networking.crafting.ICraftingSimulationRequester;
import appeng.api.networking.security.IActionHost;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEItemKey;
import appeng.api.stacks.AEKey;
import appeng.parts.AEBasePart;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.CalcBoard;
import com.projectinfinity.ae2statusui.logic.CalcStats;
import com.projectinfinity.ae2statusui.logic.MissingSeen;
import com.projectinfinity.ae2statusui.logic.RequesterRules;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.event.TickEvent;
import org.slf4j.Logger;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Logs which AE2 crafting calculations the server thread waits on, and for how long. AE2 runs a calculation on its
 * own thread but makes the server thread wait for it every tick (see CraftingCalculation.simulateFor), so a busy
 * planner shows up as lag with no name attached. Lines start with "[AE2 calc]".
 */
public final class CalcLog {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TOP = 10;
    private static final int MISSING_NAMED = 10;
    private static final int DESCRIBED_CHARS = 200;

    public static final ForgeConfigSpec SPEC;
    private static final ForgeConfigSpec.BooleanValue ENABLED;
    private static final ForgeConfigSpec.IntValue SUMMARY_SECONDS;
    private static final ForgeConfigSpec.IntValue SLOW_MS;
    private static final ForgeConfigSpec.IntValue REQUESTER_RANGE;

    static {
        ForgeConfigSpec.Builder b = new ForgeConfigSpec.Builder();
        ENABLED = b.comment("Log the AE2 crafting calculations the server thread waits on (\"[AE2 calc]\" lines).")
                .define("logCalculations", true);
        SUMMARY_SECONDS = b.comment("Seconds between summaries of the calculations that cost the most server time.")
                .defineInRange("summarySeconds", 60, 10, 3600);
        SLOW_MS = b.comment("Also log each calculation that held up the server thread at least this many ms.")
                .defineInRange("slowCalculationMs", 50, 0, 600_000);
        REQUESTER_RANGE = b.comment("Blocks from the player within which an ME Requester is listed on the Requesters "
                        + "screen. 0 = every requester on the network, in any dimension.")
                .defineInRange("requesterRange", RequesterRules.DEFAULT_RANGE, 0, 100_000);
        SPEC = b.build();
    }

    private static final CalcStats STATS = new CalcStats();
    private static final MissingSeen MISSING = new MissingSeen();
    private static long windowStart = System.nanoTime();
    private static volatile boolean failureLogged;
    /** Set when beginCraftingCalculation starts, taken by the CraftingCalculation it builds on the same thread. */
    private static final ThreadLocal<Stamp> BUILD = new ThreadLocal<>();

    private record Stamp(Object requester, Object what, long amount, long nanos) {
    }

    private CalcLog() {
    }

    public static boolean enabled() {
        return SPEC.isLoaded() && ENABLED.get();
    }

    /** The one setting that is not about the log: this is the mod's only config file. */
    public static int requesterRange() {
        return SPEC.isLoaded() ? REQUESTER_RANGE.get() : RequesterRules.DEFAULT_RANGE;
    }

    public static void building(Object requester, Object what, long amount) {
        BUILD.set(new Stamp(requester, what, amount, System.nanoTime()));
    }

    /**
     * When building the calculation for this request started: the stamp from beginCraftingCalculation if it is
     * for the same request and recent, else {@code now} (built some other way, so the build is not timed). A stamp
     * can be left over when another mod (NeoECO) cancels beginCraftingCalculation and plans the job itself.
     */
    public static long buildStart(Object requester, Object what, long amount, long now) {
        Stamp s = BUILD.get();
        BUILD.remove();
        if (s != null && s.requester == requester && s.what.equals(what) && s.amount == amount && s.nanos <= now
                && now - s.nanos < 10_000_000_000L) {
            return s.nanos;
        }
        return now;
    }

    /** A new calculation; {@code buildNanos} is the time its constructor took (inventory snapshot). */
    public static synchronized void started(String key, long buildNanos) {
        STATS.started(key);
        STATS.slice(key, buildNanos);
    }

    public static synchronized void slice(String key, long nanos) {
        STATS.slice(key, nanos);
    }

    public static synchronized void finished(String what, long amount, String source, String key, long serverNanos,
                                             long wallNanos, int ticks, String result) {
        STATS.finished(key, serverNanos, result);
        if (serverNanos >= SLOW_MS.get() * 1_000_000L) {
            LOGGER.info("[AE2 calc] {} ms of server time ({} ms wall, {} ticks): {} x{} by {} -> {}",
                    ms(serverNanos), ms(wallNanos), ticks, what, amount, source, result);
        }
    }

    /** Names what a calculation could not get, however quick it was: see {@link MissingSeen} for how often. */
    public static synchronized void missing(AEKey what, long amount, String source,
                                            List<CalcBoard.Missing<AEKey>> missing) {
        List<CalcBoard.Missing<AEKey>> most = missing.stream()
                .sorted((a, b) -> Long.compare(b.amount(), a.amount())).toList();
        // Told apart by the whole NBT; only what is printed gets cut.
        if (most.isEmpty() || !MISSING.isNews(describe(what) + " by " + source,
                most.stream().map(m -> describe(m.key())).collect(Collectors.toSet()), System.nanoTime())) {
            return;
        }
        String named = most.stream().limit(MISSING_NAMED).map(m -> m.amount() + " " + shortened(describe(m.key())))
                .collect(Collectors.joining(", "));
        if (most.size() > MISSING_NAMED) {
            named += ", and " + (most.size() - MISSING_NAMED) + " more";
        }
        LOGGER.info("[AE2 calc] missing for {} x{} by {}: {}", shortened(describe(what)), amount, source, named);
    }

    /** The id, plus an item's NBT, which is all that tells singularities or predictions apart. */
    private static String describe(AEKey key) {
        String id = key.getId().toString();
        CompoundTag tag = key instanceof AEItemKey item ? item.getTag() : null;
        return tag == null ? id : id + tag;
    }

    private static String shortened(String described) {
        return described.length() > DESCRIBED_CHARS ? described.substring(0, DESCRIBED_CHARS) + "..." : described;
    }

    /** An error in our own hooks: logged once, and that calculation is no longer tracked. AE2 carries on. */
    public static void failed(Throwable t) {
        if (!failureLogged) {
            failureLogged = true;
            LOGGER.warn("[AE2 calc] logging a calculation failed; AE2 is not affected", t);
        }
    }

    /** Every server tick (see {@link #onServerTick}): logs and resets the window when it is due. */
    public static synchronized void maybeSummary(long now) {
        long window = now - windowStart;
        if (window < SUMMARY_SECONDS.get() * 1_000_000_000L) {
            return;
        }
        if (STATS.totalNanos() > 0) {
            StringBuilder sb = new StringBuilder();
            sb.append(String.format("[AE2 calc] last %d s: server thread spent %d ms on calculations (%.1f%%), "
                            + "%d started, %d finished. Most server time:",
                    window / 1_000_000_000L, ms(STATS.totalNanos()), 100.0 * STATS.totalNanos() / window,
                    STATS.started(), STATS.finished()));
            for (CalcStats.Entry e : STATS.top(TOP)) {
                sb.append(String.format("%n  %6d ms  %4d started  %4d finished  longest %d ms  %s  [last: %s]",
                        ms(e.nanos), e.started, e.finished, ms(e.maxCalcNanos), e.key,
                        e.last.isEmpty() ? "not finished" : e.last));
            }
            LOGGER.info(sb.toString());
        }
        STATS.clear();
        windowStart = now;
    }

    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END && enabled()) {
            maybeSummary(System.nanoTime());
        }
    }

    /** Who asked for the calculation: a player, or a machine's block (and part) with its position. */
    public static String source(ICraftingSimulationRequester requester) {
        IActionSource src = requester.getActionSource();
        if (src == null) {
            return requester.getClass().getName();
        }
        if (src.player().isPresent()) {
            return "player " + src.player().get().getGameProfile().getName();
        }
        if (src.machine().isEmpty()) {
            return requester.getClass().getName();
        }
        IActionHost host = src.machine().get();
        IGridNode node = host.getActionableNode();
        Object owner = node != null ? node.getOwner() : host;
        String part = "";
        BlockEntity be = null;
        if (owner instanceof AEBasePart p) {
            part = p.getClass().getSimpleName() + " (" + p.getSide() + ") on ";
            be = p.getBlockEntity();
        } else if (owner instanceof BlockEntity b) {
            be = b;
        }
        if (be == null) {
            return owner.getClass().getName();
        }
        BlockPos pos = be.getBlockPos();
        String dim = be.getLevel() != null ? be.getLevel().dimension().location().toString() : "?";
        return part + BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(be.getType()) + " @ " + dim + " "
                + pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    private static long ms(long nanos) {
        return nanos / 1_000_000L;
    }
}
