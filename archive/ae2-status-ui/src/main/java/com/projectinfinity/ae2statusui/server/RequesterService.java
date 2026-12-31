package com.projectinfinity.ae2statusui.server;

import appeng.api.networking.IGrid;
import appeng.api.networking.crafting.ICraftingService;
import appeng.api.networking.security.IActionHost;
import appeng.menu.me.crafting.CraftingCPUMenu;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.compat.MeRequesterCompat;
import com.projectinfinity.ae2statusui.logic.RequesterRules;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Code;
import com.projectinfinity.ae2statusui.logic.RequesterRules.Op;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import com.projectinfinity.ae2statusui.net.RequesterEdit;
import com.projectinfinity.ae2statusui.net.RequesterEditReply;
import com.projectinfinity.ae2statusui.net.RequesterList;
import com.projectinfinity.ae2statusui.net.RequesterQuery;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/** Answers the Requesters screen on the server thread: the list, and checked edits. */
public final class RequesterService {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean failureLogged;

    private RequesterService() {
    }

    /** Null when the screen that asked is no longer open. */
    @Nullable
    public static RequesterList list(ServerPlayer player, RequesterQuery query) {
        CraftingCPUMenu menu = menu(player, query.containerId());
        if (menu == null) {
            return null;
        }
        try {
            return list(player, query, grid(menu));
        } catch (RuntimeException | LinkageError e) {
            warnOnce(e);
            return new RequesterList(query.containerId(), query.full(), 0, 0, false, List.of(), List.of());
        }
    }

    private static RequesterList list(ServerPlayer player, RequesterQuery query, @Nullable IGrid grid) {
        List<MeRequesterCompat.Block> all = requesters(grid);
        if (all.isEmpty()) { // also without ME Requester: nothing below may load MeRequesterCompat then
            return new RequesterList(query.containerId(), query.full(), 0, 0, false, List.of(), List.of());
        }
        int range = CalcLog.requesterRange();
        List<MeRequesterCompat.Block> near = all.stream()
                .filter(b -> inRange(range, player, b))
                .sorted(Comparator.comparingLong(MeRequesterCompat.Block::sortValue))
                .toList();
        List<RequesterList.Requester> requesters = new ArrayList<>();
        List<RequesterList.Row> rows = new ArrayList<>();
        if (query.full()) {
            ICraftingService crafting = grid.getCraftingService();
            long now = System.currentTimeMillis();
            for (MeRequesterCompat.Block block : near) {
                int slots = block.size();
                int free = 0;
                for (int i = 0; i < slots; i++) {
                    MeRequesterCompat.Slot slot = block.slot(i);
                    if (slot.rules().free()) {
                        free++;
                    }
                    if (slot.key() == null) {
                        continue;
                    }
                    RequesterWatch.Info seen = RequesterWatch.info(block.identity(), slot.key(), now);
                    boolean calculating = slot.raw() == RequesterStatus.Raw.REQUEST
                            || slot.raw() == RequesterStatus.Raw.PLAN;
                    rows.add(new RequesterList.Row(requesters.size(), i, slot.key(), RequesterList.keyHash(slot.key()),
                            slot.keep(), slot.batch(), slot.on(), slot.raw(), slot.stock(),
                            crafting.isCraftable(slot.key()) || crafting.canEmitFor(slot.key()), seen.submit(),
                            calculating ? seen.calcMs() : 0, seen.missing()));
                }
                requesters.add(new RequesterList.Requester(block.level().dimension().location(), block.pos(),
                        block.name(), block.online(), slots, free));
            }
        }
        return new RequesterList(query.containerId(), query.full(), near.size(), all.size() - near.size(), false,
                requesters, rows);
    }

    /** One result per entry, or null when the screen that sent the edit is no longer open. */
    @Nullable
    public static RequesterEditReply edit(ServerPlayer player, RequesterEdit edit) {
        CraftingCPUMenu menu = menu(player, edit.containerId());
        if (menu == null) {
            return null;
        }
        RequesterEditReply reply;
        if (player.isSpectator() || !player.mayBuild()) {
            reply = RequesterEditReply.all(edit, Code.DENIED);
        } else {
            try {
                reply = apply(player, edit, requesters(grid(menu)));
            } catch (RuntimeException | LinkageError e) {
                warnOnce(e);
                reply = RequesterEditReply.all(edit, Code.FAILED);
            }
        }
        log(player, edit, reply);
        return reply;
    }

    /** Entries are independent: one that fails does not stop the rest. */
    private static RequesterEditReply apply(ServerPlayer player, RequesterEdit edit,
                                            List<MeRequesterCompat.Block> requesters) {
        int range = CalcLog.requesterRange();
        List<RequesterEditReply.Result> results = new ArrayList<>();
        for (RequesterEdit.Entry e : edit.entries()) {
            try {
                if (e.op() == Op.ADD && e.dimIndex() == -1 && e.slot() == -1) {
                    results.add(addFirstFree(player, edit.dims(), requesters, range, e));
                } else {
                    results.add(result(change(player, edit.dims(), requesters, range, e), e));
                }
            } catch (RuntimeException | LinkageError ex) {
                LOGGER.warn("[ae2statusui] a requester edit failed", ex);
                results.add(result(Code.FAILED, e));
            }
        }
        return new RequesterEditReply(edit.containerId(), edit.opId(), results);
    }

    /** Checks one entry for a named slot against the requester as it is now, and applies it if it is allowed. */
    private static Code change(ServerPlayer player, List<ResourceLocation> dims,
                               List<MeRequesterCompat.Block> requesters, int range, RequesterEdit.Entry e) {
        MeRequesterCompat.Block block = find(dims, requesters, e);
        if (block == null) {
            return Code.GONE;
        }
        if (!inRange(range, player, block)) {
            return Code.OUT_OF_RANGE;
        }
        if (!block.level().mayInteract(player, block.pos())) {
            return Code.DENIED;
        }
        if (e.slot() < 0 || e.slot() >= block.size()) {
            return Code.BAD_VALUE;
        }
        MeRequesterCompat.Slot slot = block.slot(e.slot());
        boolean empty = slot.key() == null;
        int hash = empty ? 0 : RequesterList.keyHash(slot.key());
        return switch (e.op()) {
            case SET_ON, SET_KEEP, SET_BATCH -> set(block, slot, hash, e);
            case REMOVE -> {
                Code code = RequesterRules.checkRemove(empty, hash, e.keyHash(), slot.raw());
                if (code == Code.OK) {
                    block.remove(e.slot());
                }
                yield code;
            }
            case ADD -> {
                Code code = e.key() == null ? Code.BAD_VALUE
                        : RequesterRules.checkAdd(slot.rules(), e.keep(), e.batch());
                if (code == Code.OK) {
                    block.add(e.slot(), e.key(), e.keep(), e.batch(), e.on());
                }
                yield code;
            }
        };
    }

    private static Code set(MeRequesterCompat.Block block, MeRequesterCompat.Slot slot, int hash,
                            RequesterEdit.Entry e) {
        long current = e.op() == Op.SET_ON ? (slot.on() ? 1 : 0) : e.op() == Op.SET_KEEP ? slot.keep() : slot.batch();
        Code code = RequesterRules.checkSet(e.op(), slot.key() == null, hash, e.keyHash(), current, e.expectedOld(),
                e.newValue());
        if (code == Code.OK) {
            if (e.op() == Op.SET_ON) {
                block.setOn(e.slot(), e.newValue() == 1);
            } else if (e.op() == Op.SET_KEEP) {
                block.setKeep(e.slot(), e.newValue());
            } else {
                block.setBatch(e.slot(), e.newValue());
            }
        }
        return code;
    }

    /** Only an in-range, online requester the player may use; the reply names the slot chosen. */
    private static RequesterEditReply.Result addFirstFree(ServerPlayer player, List<ResourceLocation> dims,
                                                          List<MeRequesterCompat.Block> requesters, int range,
                                                          RequesterEdit.Entry e) {
        if (e.key() == null || !RequesterRules.validKeep(e.keep()) || !RequesterRules.validBatch(e.batch())) {
            return result(Code.BAD_VALUE, e);
        }
        List<RequesterRules.Requester> choices = new ArrayList<>();
        for (MeRequesterCompat.Block block : requesters) {
            boolean eligible = block.online() && inRange(range, player, block)
                    && block.level().mayInteract(player, block.pos());
            List<RequesterRules.Slot> slots = new ArrayList<>();
            for (int i = 0; eligible && i < block.size(); i++) {
                slots.add(block.slot(i).rules());
            }
            choices.add(new RequesterRules.Requester(block.sortValue(), eligible, slots));
        }
        RequesterRules.Pick pick = RequesterRules.firstFree(choices);
        if (pick == null) {
            return result(Code.NO_FREE_SLOT, e);
        }
        MeRequesterCompat.Block block = requesters.get(pick.requester());
        block.add(pick.slot(), e.key(), e.keep(), e.batch(), e.on());
        return new RequesterEditReply.Result(Code.OK, dims.indexOf(block.level().dimension().location()),
                block.pos().asLong(), pick.slot(), RequesterList.keyHash(e.key()));
    }

    private static RequesterEditReply.Result result(Code code, RequesterEdit.Entry e) {
        return new RequesterEditReply.Result(code, e.dimIndex(), e.pos(), e.slot());
    }

    /** Only among the requesters of this network: a position from the client is never looked up in the world. */
    @Nullable
    private static MeRequesterCompat.Block find(List<ResourceLocation> dims, List<MeRequesterCompat.Block> requesters,
                                                RequesterEdit.Entry e) {
        if (e.dimIndex() < 0 || e.dimIndex() >= dims.size()) {
            return null;
        }
        ResourceLocation dim = dims.get(e.dimIndex());
        for (MeRequesterCompat.Block block : requesters) {
            if (block.pos().asLong() == e.pos() && block.level().dimension().location().equals(dim)) {
                return block;
            }
        }
        return null;
    }

    private static boolean inRange(int range, ServerPlayer player, MeRequesterCompat.Block block) {
        Vec3 at = player.position();
        BlockPos pos = block.pos();
        return RequesterRules.inRange(range, player.level() == block.level(), at.x, at.y, at.z, pos.getX(),
                pos.getY(), pos.getZ());
    }

    /** The player's open crafting screen, if it is still the one that sent the packet. */
    @Nullable
    private static CraftingCPUMenu menu(ServerPlayer player, int containerId) {
        return player.containerMenu instanceof CraftingCPUMenu menu && menu.containerId == containerId
                && menu.stillValid(player) ? menu : null;
    }

    @Nullable
    private static IGrid grid(CraftingCPUMenu menu) {
        return menu.getTarget() instanceof IActionHost host && host.getActionableNode() != null
                ? host.getActionableNode().getGrid() : null;
    }

    /** Empty without ME Requester: MeRequesterCompat is then never loaded. */
    private static List<MeRequesterCompat.Block> requesters(@Nullable IGrid grid) {
        return grid != null && ModList.get().isLoaded(MeRequesterCompat.MOD_ID) ? MeRequesterCompat.find(grid)
                : List.of();
    }

    private static void log(ServerPlayer player, RequesterEdit edit, RequesterEditReply reply) {
        if (reply.results().isEmpty()) {
            return;
        }
        RequesterEditReply.Result first = reply.results().get(0);
        String dim = first.dimIndex() >= 0 && first.dimIndex() < edit.dims().size()
                ? edit.dims().get(first.dimIndex()).toString() : "?";
        BlockPos pos = BlockPos.of(first.pos());
        LOGGER.info("[ae2statusui] requester edit by {}: {} x{} ({} ok), first {} at {} {} {} {} slot {}",
                player.getGameProfile().getName(), edit.entries().get(0).op(), edit.entries().size(),
                reply.results().stream().filter(r -> r.code() == Code.OK).count(), first.code(), dim, pos.getX(),
                pos.getY(), pos.getZ(), first.slot());
    }

    /** The list is polled, so a lasting fault must not fill the log. */
    private static void warnOnce(Throwable t) {
        if (!failureLogged) {
            failureLogged = true;
            LOGGER.warn("[ae2statusui] could not read the ME Requesters", t);
        }
    }
}
