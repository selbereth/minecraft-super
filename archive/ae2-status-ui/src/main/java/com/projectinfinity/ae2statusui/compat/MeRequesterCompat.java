package com.projectinfinity.ae2statusui.compat;

import appeng.api.networking.IGrid;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.almostreliable.merequester.requester.RequesterBlockEntity;
import com.almostreliable.merequester.requester.Requests;
import com.almostreliable.merequester.requester.StorageManager;
import com.almostreliable.merequester.requester.status.StatusState;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.logic.RequesterRules;
import com.projectinfinity.ae2statusui.logic.RequesterStatus;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Optional ME Requester bridge, the only class that touches its types. Server thread only.
 * Only touch this class after checking ModList.isLoaded("merequester").
 */
public final class MeRequesterCompat {
    public static final String MOD_ID = "merequester";
    private static final Logger LOGGER = LogUtils.getLogger();

    private static Field statusField;
    private static boolean statusUnreadable;

    /**
     * One slot as it is now.
     *
     * @param key    null for an empty slot
     * @param buffer crafted items still to be stored
     * @param stock  amount in the network, -1 if not known yet
     */
    public record Slot(@Nullable AEKey key, long keep, long batch, boolean on, RequesterStatus.Raw raw, long buffer,
                       long stock) {
        public RequesterRules.Slot rules() {
            return new RequesterRules.Slot(key == null, raw, buffer);
        }
    }

    /** One requester block. */
    public static final class Block {
        private final RequesterBlockEntity entity;
        private final ServerLevel level;

        private Block(RequesterBlockEntity entity, ServerLevel level) {
            this.entity = entity;
            this.level = level;
        }

        /** The block entity, which is what calculations and job submits name as their requester. */
        public Object identity() {
            return entity;
        }

        public ServerLevel level() {
            return level;
        }

        public BlockPos pos() {
            return entity.getBlockPos();
        }

        public String name() {
            return entity.getTerminalName().getString();
        }

        public boolean online() {
            return entity.getMainNode().isActive();
        }

        public long sortValue() {
            return entity.getSortValue();
        }

        public int size() {
            return entity.getRequests().size();
        }

        public Slot slot(int slot) {
            Requests.Request request = entity.getRequests().get(slot);
            StorageManager.Storage storage = entity.getStorageManager().get(slot);
            return new Slot(request.getKey(), request.getAmount(), request.getBatch(), request.getState(),
                    raw(entity, slot), storage.getBufferAmount(), storage.getKnownAmount());
        }

        public void setOn(int slot, boolean on) {
            entity.getRequests().get(slot).updateState(on);
        }

        /** ME Requester empties the slot for a value of 0 or less: check the bounds first. */
        public void setKeep(int slot, long keep) {
            entity.getRequests().get(slot).updateAmount(keep);
        }

        public void setBatch(int slot, long batch) {
            entity.getRequests().get(slot).updateBatch(batch);
        }

        public void add(int slot, AEKey key, long keep, long batch, boolean on) {
            entity.getRequests().setStack(slot, new GenericStack(key, keep));
            setBatch(slot, batch);
            setOn(slot, on);
        }

        public void remove(int slot) {
            entity.getRequests().setStack(slot, null);
        }
    }

    private MeRequesterCompat() {
    }

    /** The loaded requesters on the network, powered or not. */
    public static List<Block> find(IGrid grid) {
        List<Block> out = new ArrayList<>();
        for (RequesterBlockEntity entity : grid.getMachines(RequesterBlockEntity.class)) {
            if (!entity.isRemoved() && entity.getLevel() instanceof ServerLevel level) {
                out.add(new Block(entity, level));
            }
        }
        return out;
    }

    /**
     * The request's real status, which is private: the public one shows calculating as idle. Falls back to that one
     * if a different ME Requester version can't be read.
     */
    private static RequesterStatus.Raw raw(RequesterBlockEntity entity, int slot) {
        if (!statusUnreadable) {
            try {
                if (statusField == null) {
                    Field field = RequesterBlockEntity.class.getDeclaredField("requestStatus");
                    field.setAccessible(true);
                    statusField = field;
                }
                StatusState[] states = (StatusState[]) statusField.get(entity);
                return RequesterStatus.Raw.of(states[slot].type().ordinal());
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                statusUnreadable = true;
                LOGGER.warn("[ae2statusui] could not read ME Requester's status; calculating will show as idle", e);
            }
        }
        return RequesterStatus.Raw.of(entity.getRequests().get(slot).getClientStatus().ordinal());
    }
}
