package com.projectinfinity.ae2statusui.server;

import appeng.api.config.Actionable;
import appeng.api.config.LockCraftingMode;
import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.networking.IGrid;
import appeng.api.networking.IManagedGridNode;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.crafting.execution.CraftingCpuLogic;
import appeng.crafting.inv.ListCraftingInventory;
import appeng.helpers.patternprovider.PatternProviderLogic;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.helpers.patternprovider.PatternProviderTarget;
import appeng.me.service.CraftingService;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.PushWhy;
import com.projectinfinity.ae2statusui.mixin.CraftingCpuLogicAccessor;
import com.projectinfinity.ae2statusui.mixin.PatternProviderLogicAccessor;
import com.projectinfinity.ae2statusui.net.ClockReply;
import it.unimi.dsi.fastutil.objects.Object2LongMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * For every item a job still has to send out, finds what is in the way, by repeating the checks AE2 makes before
 * pushing a pattern. Read only: nothing is extracted, inserted or loaded.
 */
final class PushDiagnosis {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int MAX_ITEMS = 512;
    private static final int MAX_PROVIDERS = 32;
    private static boolean warned;

    private PushDiagnosis() {
    }

    private static final String ADV_LOGIC = "net.pedroksl.advanced_ae.common.logic.AdvPatternProviderLogic";
    private static final String ADV_PATTERN = "net.pedroksl.advanced_ae.common.patterns.AdvPatternDetails";

    /** What one provider says. pos and machine are null when it cannot be told. */
    private record Verdict(PushWhy why, @Nullable AEKey other, @Nullable BlockPos pos, @Nullable Component machine) {
    }

    /**
     * What one craft would take out of the CPU: for each input slot, the keys the CPU actually holds for it (which
     * may be substitutes). missing is what it is short of; empty if it can make one.
     */
    private record Plan(Map<AEKey, Long> missing, List<List<GenericStack>> slots) {
    }

    /** One side a provider can push to. */
    private static final class Side {
        BlockPos pos;
        Component name;
        @Nullable
        BlockEntity target;
        @Nullable
        ICraftingMachine machine;
        @Nullable
        PatternProviderTarget adapter;
        @Nullable
        Boolean holdsInput; // looked up only when blocking, once per request
    }

    /** A pattern provider of AE2's or Advanced AE's kind, read once per request. */
    private static final class Probe {
        boolean advanced; // Advanced AE's, which can push different ingredients into different faces
        Level level;
        BlockPos here;
        Component name;
        boolean online;
        IActionSource source;
        final List<Side> sides = new ArrayList<>();
        boolean blocking;
        boolean advancedBlocking; // ExtendedAE Plus
        Set<AEKey> patternInputs = Set.of(); // only read when blocking
        LockCraftingMode lock = LockCraftingMode.NONE;
        List<GenericStack> held = List.of(); // leftovers of the last batch that did not fit
        @Nullable
        Direction heldSide;
    }

    static List<ClockReply.Why> of(Object logic, @Nullable IGrid grid, Level level) {
        if (grid == null || !(grid.getCraftingService() instanceof CraftingService service)) {
            return List.of();
        }
        try {
            if (!(jobOf(logic) instanceof RecipeHolder job)) {
                return List.of();
            }
            ListCraftingInventory inventory = inventoryOf(logic);
            Map<ICraftingProvider, Optional<Probe>> probes = new IdentityHashMap<>();
            Map<AEKey, ClockReply.Why> out = new LinkedHashMap<>();
            for (IPatternDetails pattern : job.ae2statusui$pending()) {
                if (out.size() >= MAX_ITEMS) {
                    break;
                }
                ClockReply.Why why;
                try {
                    why = check(pattern, service, inventory, level, probes);
                } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                    warnOnce(e); // one broken pattern or machine must not hide the others
                    continue;
                }
                for (GenericStack output : pattern.getOutputs()) {
                    if (output == null) {
                        continue;
                    }
                    ClockReply.Why have = out.get(output.what());
                    if (have == null || why.why().ordinal() < have.why().ordinal()) {
                        out.put(output.what(), why.forItem(output.what()));
                    }
                }
            }
            try {
                addLeftovers(job, service, probes, out);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                warnOnce(e);
            }
            return new ArrayList<>(out.values());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            warnOnce(e);
            return List.of();
        }
    }

    /**
     * Where each pattern's ingredients go, as "block dimension x y z". With several providers or faces it is always
     * the same one of them, whatever order AE2 offers them in. Patterns with no known place are left out.
     */
    static Map<IPatternDetails, String> machines(Iterable<IPatternDetails> patterns, CraftingService service) {
        Map<IPatternDetails, String> out = new HashMap<>();
        Map<ICraftingProvider, Optional<Probe>> probes = new IdentityHashMap<>();
        for (IPatternDetails pattern : patterns) {
            if (out.size() >= MAX_ITEMS) {
                break;
            }
            try {
                TreeSet<String> machines = new TreeSet<>();
                TreeSet<String> providers = new TreeSet<>(); // used if no machine can be seen
                int best = 0;
                int asked = 0;
                for (ICraftingProvider provider : service.getProviders(pattern)) {
                    Probe p = probe(provider, probes);
                    boolean seen = false;
                    if (p != null) {
                        for (Side side : p.sides) {
                            int fit = fit(side, pattern);
                            if (fit < 0) {
                                continue;
                            }
                            seen = true;
                            if (fit > best) {
                                best = fit;
                                machines.clear();
                            }
                            if (fit == best) {
                                machines.add(describe(p.level, side.pos));
                            }
                        }
                    }
                    if (!seen) {
                        BlockEntity be = blockEntityOf(provider);
                        if (be != null && be.getLevel() != null) {
                            providers.add(describe(be.getLevel(), be.getBlockPos()));
                        }
                    }
                    if (++asked >= MAX_PROVIDERS) {
                        break;
                    }
                }
                TreeSet<String> from = machines.isEmpty() ? providers : machines;
                if (!from.isEmpty()) {
                    out.put(pattern, from.first());
                }
            } catch (RuntimeException | LinkageError e) {
                warnOnce(e);
            }
        }
        return out;
    }

    /**
     * How surely the pattern's ingredients go to this side: 1 for a crafting machine, or a block that takes or already
     * holds one of them; 0 for one that only has an inventory (AE2's own blocks show an empty one); -1 if it cannot
     * take this kind of pattern.
     */
    private static int fit(Side side, IPatternDetails pattern) {
        if (side.machine != null && side.machine.acceptsPlans()) {
            return 1;
        }
        if (side.adapter == null || !pattern.supportsPushInputsToExternalInventory()) {
            return -1;
        }
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length > 0
                    && (side.adapter.insert(possible[0].what(), possible[0].amount(), Actionable.SIMULATE) > 0
                    || side.adapter.containsPatternInput(Set.of(possible[0].what().dropSecondary())))) {
                return 1;
            }
        }
        return 0;
    }

    private static String describe(Level level, BlockPos pos) {
        return BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()) + " " + level.dimension().location()
                + " " + pos.getX() + " " + pos.getY() + " " + pos.getZ();
    }

    /**
     * AE2 sends a craft as soon as the machine takes some of every ingredient, and keeps the rest in the provider.
     * Such a craft counts as sent, so it may no longer be pending at all: look at what the job is waiting to get
     * back, and say so if a provider for it is still holding ingredients.
     */
    private static void addLeftovers(RecipeHolder job, CraftingService service,
                                     Map<ICraftingProvider, Optional<Probe>> probes,
                                     Map<AEKey, ClockReply.Why> out) throws ReflectiveOperationException {
        if (!(field(job, "waitingFor") instanceof ListCraftingInventory waiting)) {
            return;
        }
        int seen = 0;
        for (Object2LongMap.Entry<AEKey> entry : waiting.list) {
            if (entry.getLongValue() <= 0) {
                continue;
            }
            if (++seen > MAX_ITEMS) {
                return;
            }
            ClockReply.Why held = leftoverFor(entry.getKey(), service, probes);
            if (held != null && (out.containsKey(entry.getKey()) || out.size() < MAX_ITEMS)) {
                out.put(entry.getKey(), held);
            }
        }
    }

    @Nullable
    private static ClockReply.Why leftoverFor(AEKey item, CraftingService service,
                                              Map<ICraftingProvider, Optional<Probe>> probes) {
        for (IPatternDetails pattern : service.getCraftingFor(item)) {
            int asked = 0;
            for (ICraftingProvider provider : service.getProviders(pattern)) {
                if (++asked > MAX_PROVIDERS) {
                    break;
                }
                Probe p = probe(provider, probes);
                if (p != null && p.online && holdsPartOf(p.held, pattern)) {
                    Verdict v = clearing(p, null);
                    return new ClockReply.Why(item, v.why(), v.other(), 0, v.pos(), v.machine());
                }
            }
        }
        return null;
    }

    private static boolean holdsPartOf(List<GenericStack> held, IPatternDetails pattern) {
        for (GenericStack stack : held) {
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                for (GenericStack option : input.getPossibleInputs()) {
                    if (option.what().dropSecondary().equals(stack.what().dropSecondary())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static ClockReply.Why check(IPatternDetails pattern, CraftingService service,
                                        @Nullable ListCraftingInventory inventory, Level level,
                                        Map<ICraftingProvider, Optional<Probe>> probes)
            throws ReflectiveOperationException {
        AEKey item = pattern.getPrimaryOutput().what();
        Plan plan = plan(pattern, inventory, level);
        Verdict best = null;
        int asked = 0;
        for (ICraftingProvider provider : service.getProviders(pattern)) {
            Probe p = probe(provider, probes);
            Verdict v = p != null ? ask(p, pattern, plan) : askUnknown(provider);
            if (best == null || v.why().ordinal() < best.why().ordinal()) {
                best = v;
            }
            if (++asked >= MAX_PROVIDERS) {
                break;
            }
        }
        if (best == null) {
            return new ClockReply.Why(item, PushWhy.NO_PROVIDER, null, 0, null, null);
        }
        if (!plan.missing().isEmpty()) {
            Map.Entry<AEKey, Long> first = plan.missing().entrySet().iterator().next();
            return new ClockReply.Why(item, PushWhy.MISSING_INPUT, first.getKey(), first.getValue(), best.pos(),
                    best.machine());
        }
        return new ClockReply.Why(item, best.why(), best.other(), 0, best.pos(), best.machine());
    }

    /** What one craft would take. Without an inventory to look in, the first choice for every slot. */
    private static Plan plan(IPatternDetails pattern, @Nullable ListCraftingInventory inventory, Level level) {
        Map<AEKey, Long> used = new HashMap<>(); // the same item may fill several slots
        Map<AEKey, Long> missing = new LinkedHashMap<>();
        List<List<GenericStack>> slots = new ArrayList<>();
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            long crafts = input.getMultiplier();
            GenericStack[] possible = input.getPossibleInputs();
            if (possible.length == 0) {
                continue;
            }
            List<GenericStack> slot = new ArrayList<>(1);
            for (GenericStack option : possible) {
                if (inventory == null || crafts <= 0 || option.amount() <= 0) {
                    break;
                }
                for (AEKey key : inventory.findFuzzyTemplates(option.what())) {
                    if (!input.isValid(key, level)) {
                        continue;
                    }
                    long free = inventory.extract(key, Long.MAX_VALUE, Actionable.SIMULATE) - used.getOrDefault(key, 0L);
                    long take = Math.min(crafts, Math.max(0, free) / option.amount());
                    if (take > 0) {
                        used.merge(key, take * option.amount(), Long::sum);
                        slot.add(new GenericStack(key, take * option.amount()));
                        crafts -= take;
                    }
                }
            }
            if (crafts > 0 && inventory != null) {
                missing.merge(possible[0].what(), crafts * possible[0].amount(), Long::sum);
            }
            if (slot.isEmpty()) {
                slot.add(new GenericStack(possible[0].what(), possible[0].amount() * input.getMultiplier()));
            }
            slots.add(slot);
        }
        return new Plan(missing, slots);
    }

    /** The provider's state, or null if it is a kind we cannot look into. */
    @Nullable
    private static Probe probe(ICraftingProvider provider, Map<ICraftingProvider, Optional<Probe>> probes) {
        Optional<Probe> have = probes.get(provider);
        if (have == null) {
            Probe p = null;
            try {
                if (provider instanceof PatternProviderLogic logic) {
                    p = probeAe2(logic);
                } else if (isAdvanced(provider.getClass())) {
                    p = probeAdvanced(provider);
                }
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                warnOnce(e);
            }
            have = Optional.ofNullable(p);
            probes.put(provider, have);
        }
        return have.orElse(null);
    }

    private static boolean isAdvanced(Class<?> type) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            if (c.getName().equals(ADV_LOGIC)) {
                return true;
            }
        }
        return false;
    }

    private static Probe probeAe2(PatternProviderLogic logic) throws ReflectiveOperationException {
        PatternProviderLogicAccessor access = (PatternProviderLogicAccessor) (Object) logic;
        Probe p = new Probe();
        if (!locate(p, access.ae2statusui$host().getBlockEntity(), access.ae2statusui$mainNode())) {
            return p;
        }
        p.source = access.ae2statusui$actionSource();
        p.lock = logic.getCraftingLockedReason();
        p.held = access.ae2statusui$sendList();
        p.heldSide = access.ae2statusui$sendDirection();
        p.blocking = logic.isBlocking();
        if (p.blocking) {
            p.patternInputs = access.ae2statusui$patternInputs();
            p.advancedBlocking = advancedBlocking(logic);
        }
        addSides(p, access.ae2statusui$activeSides());
        return p;
    }

    /** Advanced AE's provider is a copy of AE2's with the same fields, but is optional: read it by reflection. */
    @SuppressWarnings("unchecked")
    private static Probe probeAdvanced(Object logic) throws ReflectiveOperationException {
        Probe p = new Probe();
        p.advanced = true;
        if (!locate(p, blockEntityOf(logic), (IManagedGridNode) field(logic, "mainNode"))) {
            return p;
        }
        p.source = (IActionSource) field(logic, "actionSource");
        p.lock = (LockCraftingMode) call(logic, "getCraftingLockedReason");
        p.held = (List<GenericStack>) field(logic, "sendList");
        p.heldSide = (Direction) field(logic, "sendDirection");
        p.blocking = (Boolean) call(logic, "isBlocking");
        if (p.blocking) {
            p.patternInputs = (Set<AEKey>) field(logic, "patternInputs");
            p.advancedBlocking = advancedBlocking(logic);
        }
        Method sides = Class.forName(ADV_LOGIC, false, logic.getClass().getClassLoader())
                .getDeclaredMethod("getActiveSides");
        sides.setAccessible(true);
        addSides(p, (Set<Direction>) sides.invoke(logic));
        return p;
    }

    /** Fills in where the provider is. False if it is offline. */
    private static boolean locate(Probe p, @Nullable BlockEntity be, IManagedGridNode node) {
        if (be == null || be.getLevel() == null) {
            return false;
        }
        p.level = be.getLevel();
        p.here = be.getBlockPos();
        p.name = be.getBlockState().getBlock().getName();
        p.online = node.isActive();
        return p.online;
    }

    private static void addSides(Probe p, Set<Direction> directions) {
        for (Direction direction : directions) {
            BlockPos pos = p.here.relative(direction);
            if (!p.level.isLoaded(pos) || p.level.getBlockState(pos).isAir()) {
                continue;
            }
            Side side = new Side();
            side.pos = pos;
            side.name = p.level.getBlockState(pos).getBlock().getName();
            side.target = p.level.getBlockEntity(pos);
            side.machine = ICraftingMachine.of(p.level, pos, direction.getOpposite(), side.target);
            if (side.machine == null || !side.machine.acceptsPlans()) {
                side.adapter = PatternProviderTarget.get(p.level, pos, side.target, direction.getOpposite(), p.source);
                if (side.adapter == null && side.machine == null) {
                    continue; // nothing here that can take ingredients
                }
            }
            p.sides.add(side);
        }
    }

    /** ExtendedAE Plus adds this setting to both kinds of provider. */
    private static boolean advancedBlocking(Object logic) throws ReflectiveOperationException {
        try {
            return (Boolean) call(logic, "eap$getAdvancedBlocking");
        } catch (NoSuchMethodException e) {
            return false; // ExtendedAE Plus is not installed
        }
    }

    /** The checks of AE2's PatternProviderLogic.pushPattern (Advanced AE's are the same). */
    private static Verdict ask(Probe p, IPatternDetails pattern, Plan plan) throws ReflectiveOperationException {
        if (!p.online) {
            return new Verdict(PushWhy.OFFLINE, null, p.here, p.name);
        }
        Verdict best = null;
        for (Side side : p.sides) {
            Verdict v;
            if (side.machine != null && side.machine.acceptsPlans()) {
                v = new Verdict(PushWhy.READY, null, side.pos, side.name);
            } else if (side.adapter == null || !pattern.supportsPushInputsToExternalInventory()) {
                // A crafting pattern needs a crafting machine; this one is not taking plans right now.
                if (side.machine == null) {
                    continue;
                }
                v = new Verdict(PushWhy.BUSY, null, side.pos, side.name);
            } else if (blocked(p, side, pattern)) {
                v = new Verdict(PushWhy.NOT_EMPTY, null, side.pos, side.name);
            } else {
                AEKey refused = refused(p, side, pattern, plan);
                v = new Verdict(refused == null ? PushWhy.READY : PushWhy.WONT_TAKE, refused, side.pos, side.name);
            }
            if (best == null || v.why().ordinal() < best.why().ordinal()) {
                best = v;
            }
        }
        // The provider's own state comes before the machine's.
        if (!p.held.isEmpty()) {
            return clearing(p, best);
        }
        if (p.lock != LockCraftingMode.NONE) {
            return new Verdict(locked(p.lock), null, best != null ? best.pos() : p.here,
                    best != null ? best.machine() : p.name);
        }
        return best != null ? best : new Verdict(PushWhy.NO_MACHINE, null, p.here, p.name);
    }

    /** Names the machine the leftovers are going to, and the first thing still waiting to go in. */
    private static Verdict clearing(Probe p, @Nullable Verdict best) {
        BlockPos pos = best != null ? best.pos() : p.here;
        Component name = best != null ? best.machine() : p.name;
        if (p.heldSide != null) {
            BlockPos to = p.here.relative(p.heldSide);
            if (p.level.isLoaded(to) && !p.level.getBlockState(to).isAir()) {
                pos = to;
                name = p.level.getBlockState(to).getBlock().getName();
            }
        }
        AEKey held = p.held.isEmpty() ? null : p.held.get(0).what();
        return new Verdict(PushWhy.CLEARING, held, pos, name);
    }

    private static boolean blocked(Probe p, Side side, IPatternDetails pattern) {
        if (!p.blocking) {
            return false;
        }
        if (side.holdsInput == null) {
            side.holdsInput = side.adapter.containsPatternInput(p.patternInputs);
        }
        // ExtendedAE Plus's advanced blocking lets it through if the machine holds every input of this pattern.
        return side.holdsInput && !(p.advancedBlocking && holdsEveryInput(side.adapter, pattern));
    }

    private static boolean holdsEveryInput(PatternProviderTarget adapter, IPatternDetails pattern) {
        for (IPatternDetails.IInput input : pattern.getInputs()) {
            boolean found = false;
            for (GenericStack option : input.getPossibleInputs()) {
                if (adapter.containsPatternInput(Set.of(option.what().dropSecondary()))) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /** The first ingredient the machine would take none of, or null. */
    @Nullable
    private static AEKey refused(Probe p, Side side, IPatternDetails pattern, Plan plan)
            throws ReflectiveOperationException {
        Class<?> directional = p.advanced ? directionalType(pattern) : null;
        AEKey byFace = null;
        if (directional != null) {
            // Advanced AE first tries each ingredient on the face the pattern names, then everything on one face.
            Method faceOf = directional.getMethod("getDirectionSideForInputKey", AEKey.class);
            for (List<GenericStack> slot : plan.slots()) {
                GenericStack stack = slot.get(0);
                Direction face = (Direction) faceOf.invoke(pattern, stack.what());
                PatternProviderTarget adapter = face == null ? side.adapter
                        : PatternProviderTarget.get(p.level, side.pos, side.target, face, p.source);
                if (adapter == null || adapter.insert(stack.what(), stack.amount(), Actionable.SIMULATE) == 0) {
                    byFace = stack.what();
                    break;
                }
            }
            if (byFace == null) {
                return null;
            }
        }
        for (List<GenericStack> slot : plan.slots()) {
            for (GenericStack stack : slot) {
                if (side.adapter.insert(stack.what(), stack.amount(), Actionable.SIMULATE) == 0) {
                    return byFace != null ? byFace : stack.what();
                }
            }
        }
        return null;
    }

    /** Advanced AE's pattern interface, if this pattern sends ingredients to particular faces; else null. */
    @Nullable
    private static Class<?> directionalType(IPatternDetails pattern) throws ReflectiveOperationException {
        Class<?> type;
        try {
            type = Class.forName(ADV_PATTERN, false, pattern.getClass().getClassLoader());
        } catch (ClassNotFoundException e) {
            return null;
        }
        return type.isInstance(pattern) && (Boolean) type.getMethod("directionalInputsSet").invoke(pattern)
                ? type : null;
    }

    /** Another mod's provider: all it can tell us is whether it is locked, and whether it is busy. */
    private static Verdict askUnknown(ICraftingProvider provider) {
        BlockEntity be = blockEntityOf(provider);
        BlockPos pos = be != null ? be.getBlockPos() : null;
        Component name = be != null ? be.getBlockState().getBlock().getName() : null;
        PushWhy why = PushWhy.UNCHECKED;
        try {
            if (call(provider, "getCraftingLockedReason") instanceof LockCraftingMode mode
                    && mode != LockCraftingMode.NONE) {
                why = locked(mode);
            }
        } catch (ReflectiveOperationException e) {
            // no lock setting on this provider
        }
        if (why == PushWhy.UNCHECKED && provider.isBusy()) {
            why = PushWhy.BUSY;
        }
        return new Verdict(why, null, pos, name);
    }

    private static PushWhy locked(LockCraftingMode mode) {
        return mode == LockCraftingMode.LOCK_UNTIL_RESULT ? PushWhy.LOCKED_RESULT : PushWhy.LOCKED_REDSTONE;
    }

    /** Advanced AE's (and most add-ons') provider logic keeps its block in a field called host. */
    @Nullable
    private static BlockEntity blockEntityOf(Object provider) {
        if (provider instanceof BlockEntity be) {
            return be;
        }
        try {
            Object host = field(provider, "host");
            if (host != null && host.getClass().getMethod("getBlockEntity").invoke(host) instanceof BlockEntity be) {
                return be;
            }
        } catch (ReflectiveOperationException e) {
            // this provider has no block to point at
        }
        return null;
    }

    @Nullable
    static Object jobOf(Object logic) throws ReflectiveOperationException {
        if (logic instanceof CraftingCpuLogic l) {
            return ((CraftingCpuLogicAccessor) (Object) l).ae2statusui$job();
        }
        return field(logic, "job");
    }

    @Nullable
    private static ListCraftingInventory inventoryOf(Object logic) throws ReflectiveOperationException {
        Object inventory = logic instanceof CraftingCpuLogic l ? l.getInventory() : field(logic, "inventory");
        return inventory instanceof ListCraftingInventory i ? i : null;
    }

    private static Object call(Object target, String method) throws ReflectiveOperationException {
        return target.getClass().getMethod(method).invoke(target);
    }

    @Nullable
    static Object field(Object target, String name) throws ReflectiveOperationException {
        for (Class<?> c = target.getClass(); c != null; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(target);
            } catch (NoSuchFieldException e) {
                // look in the parent class
            }
        }
        return null;
    }

    private static void warnOnce(Throwable e) {
        if (!warned) {
            warned = true;
            LOGGER.warn("[ae2statusui] could not work out why a craft is waiting", e);
        }
    }
}
