package com.projectinfinity.ae2statusui.server;

import appeng.api.crafting.IPatternDetails;
import appeng.api.implementations.blockentities.ICraftingMachine;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.networking.IInWorldGridNodeHost;
import appeng.api.networking.crafting.ICraftingProvider;
import appeng.api.networking.security.IActionHost;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import appeng.block.crafting.PatternProviderBlock;
import appeng.helpers.patternprovider.PatternProviderLogicHost;
import appeng.me.InWorldGridNode;
import appeng.menu.me.crafting.CraftingCPUMenu;
import appeng.parts.AEBasePart;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.PushTargets;
import com.projectinfinity.ae2statusui.net.LocateReply;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Finds who makes an item by asking every node of the network, not just AE2's own pattern providers: any
 * {@link ICraftingProvider} counts (Advanced AE providers, assembler matrix, other addons), whether the item is
 * the pattern's first output or a by-product, and whether or not the provider is online.
 */
public final class ServerLocate {
    private static final Logger LOGGER = LogUtils.getLogger();

    private record Found(LocateReply.Spot spot, double distance, boolean here) {
    }

    private record Where(ServerLevel level, BlockPos pos, @Nullable Direction face, Component name, Object owner) {
    }

    private ServerLocate() {
    }

    /** Null when the screen that asked is no longer open. Only looks at that screen's own network. */
    @Nullable
    public static LocateReply answer(ServerPlayer player, int containerId, AEKey what) {
        if (!(player.containerMenu instanceof CraftingCPUMenu menu) || menu.containerId != containerId) {
            return null;
        }
        IGrid grid = null;
        if (menu.getTarget() instanceof IActionHost host && host.getActionableNode() != null) {
            grid = host.getActionableNode().getGrid();
        }
        if (grid == null || what == null) {
            return new LocateReply(containerId, LocateReply.Result.UNAVAILABLE, 0, List.of());
        }
        Map<String, Found> found = new LinkedHashMap<>();
        for (IGridNode node : grid.getNodes()) {
            // One broken provider (any addon) must not hide the others.
            try {
                ICraftingProvider provider = node.getService(ICraftingProvider.class);
                if (provider == null) {
                    continue;
                }
                boolean makes = makes(provider, what);
                boolean emits = !makes && provider.getEmitableItems().contains(what);
                if (!makes && !emits) {
                    continue;
                }
                Where where = where(node);
                if (where == null) {
                    continue;
                }
                List<LocateReply.Target> targets = emits ? List.of() : targets(where);
                var dim = where.level().dimension();
                boolean here = player.level().dimension() == dim;
                double distance = here ? player.blockPosition().distSqr(where.pos()) : 0;
                LocateReply.Spot spot = new LocateReply.Spot(dim.location(), where.pos(), where.name(),
                        node.isActive(), emits, targets);
                found.put(GlobalPos.of(dim, where.pos()) + "/" + where.face(), new Found(spot, distance, here));
            } catch (RuntimeException | LinkageError e) {
                LOGGER.warn("[ae2statusui] could not read a crafting provider", e);
            }
        }
        if (found.isEmpty()) {
            return new LocateReply(containerId, LocateReply.Result.NONE, 0, List.of());
        }
        List<Found> sorted = new ArrayList<>(found.values());
        // Working ones first, then the ones with a machine, then the nearest.
        sorted.sort(Comparator.<Found, Boolean>comparing(f -> !f.spot().online())
                .thenComparing(f -> f.spot().targets().isEmpty())
                .thenComparing(f -> !f.here())
                .thenComparingDouble(Found::distance));
        List<LocateReply.Spot> spots = sorted.stream().limit(LocateReply.MAX_SPOTS).map(Found::spot).toList();
        return new LocateReply(containerId, LocateReply.Result.FOUND, sorted.size(), spots);
    }

    private static boolean makes(ICraftingProvider provider, AEKey what) {
        for (IPatternDetails pattern : provider.getAvailablePatterns()) {
            for (GenericStack out : pattern.getOutputs()) {
                if (out != null && what.equals(out.what())) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static Where where(IGridNode node) {
        Object owner = node.getOwner();
        if (owner instanceof AEBasePart part && part.getBlockEntity() != null
                && part.getBlockEntity().getLevel() instanceof ServerLevel level) {
            return new Where(level, part.getBlockEntity().getBlockPos(), part.getSide(),
                    part.getPartItem().asItem().getDescription(), owner);
        }
        if (owner instanceof BlockEntity be && be.getLevel() instanceof ServerLevel level) {
            return new Where(level, be.getBlockPos(), null, be.getBlockState().getBlock().getName(), owner);
        }
        if (node instanceof InWorldGridNode inWorld) {
            BlockPos pos = inWorld.getLocation();
            return new Where(node.getLevel(), pos, null, node.getLevel().getBlockState(pos).getBlock().getName(),
                    owner);
        }
        return null;
    }

    /** Never loads a chunk: a machine in an unloaded one is left out. */
    private static List<LocateReply.Target> targets(Where where) {
        ServerLevel level = where.level();
        BlockPos pos = where.pos();
        BlockState state = level.getBlockState(pos);
        boolean pushes = where.owner() instanceof PatternProviderLogicHost
                || state.hasProperty(PatternProviderBlock.PUSH_DIRECTION)
                || where.owner().getClass().getSimpleName().contains("PatternProvider");
        if (!pushes) {
            return List.of(); // the provider does the work itself
        }
        Direction fixed = where.face() == null && state.hasProperty(PatternProviderBlock.PUSH_DIRECTION)
                ? state.getValue(PatternProviderBlock.PUSH_DIRECTION).getDirection()
                : null;
        List<LocateReply.Target> out = new ArrayList<>();
        for (Direction d : PushTargets.select(where.face(), fixed, d -> isMachine(level, pos.relative(d), d))) {
            BlockPos target = pos.relative(d);
            if (level.isLoaded(target) && !level.getBlockState(target).isAir()) {
                out.add(new LocateReply.Target(target, level.getBlockState(target).getBlock().getName()));
            }
        }
        return out;
    }

    /** A block entity that is not part of the network, or a crafting machine such as a molecular assembler. */
    private static boolean isMachine(ServerLevel level, BlockPos pos, Direction from) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(pos);
        return be != null && (!(be instanceof IInWorldGridNodeHost)
                || ICraftingMachine.of(be, from.getOpposite()) != null);
    }
}
