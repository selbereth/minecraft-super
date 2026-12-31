package com.projectinfinity.ae2statusui.server;

import appeng.api.crafting.IPatternDetails;
import appeng.api.stacks.AEKey;
import appeng.api.stacks.GenericStack;
import com.projectinfinity.ae2statusui.logic.Recipe;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

/** Turns AE2 patterns into {@link Recipe}s and keeps them in a crafting job's saved data. */
public final class JobRecipes {
    /** Our own entry in the job's NBT. AE2 ignores it, so removing this mod from a server loses nothing. */
    public static final String NBT = "ae2statusui:recipes";
    /** A slot with substitutes can list a whole item tag; the first few are enough. */
    public static final int MAX_ALTERNATIVES = 16;

    private JobRecipes() {
    }

    public static Set<Recipe<AEKey>> of(Collection<? extends IPatternDetails> patterns) {
        Set<Recipe<AEKey>> out = new LinkedHashSet<>();
        for (IPatternDetails pattern : patterns) {
            List<AEKey> outputs = new ArrayList<>();
            for (GenericStack s : pattern.getOutputs()) {
                if (s != null) {
                    outputs.add(s.what());
                }
            }
            List<List<AEKey>> inputs = new ArrayList<>();
            for (IPatternDetails.IInput input : pattern.getInputs()) {
                List<AEKey> slot = new ArrayList<>();
                for (GenericStack s : input.getPossibleInputs()) {
                    if (s != null && slot.size() < MAX_ALTERNATIVES) {
                        slot.add(s.what());
                    }
                }
                if (!slot.isEmpty() && !inputs.contains(slot)) {
                    inputs.add(slot);
                }
            }
            out.add(new Recipe<>(outputs, inputs));
        }
        return out;
    }

    public static ListTag write(Collection<Recipe<AEKey>> recipes) {
        ListTag list = new ListTag();
        for (Recipe<AEKey> r : recipes) {
            CompoundTag tag = new CompoundTag();
            tag.put("o", writeKeys(r.outputs()));
            ListTag slots = new ListTag();
            for (List<AEKey> slot : r.inputs()) {
                CompoundTag s = new CompoundTag();
                s.put("a", writeKeys(slot));
                slots.add(s);
            }
            tag.put("i", slots);
            list.add(tag);
        }
        return list;
    }

    public static Set<Recipe<AEKey>> read(CompoundTag jobTag) {
        Set<Recipe<AEKey>> out = new LinkedHashSet<>();
        ListTag list = jobTag.getList(NBT, Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tag = list.getCompound(i);
            List<List<AEKey>> inputs = new ArrayList<>();
            ListTag slots = tag.getList("i", Tag.TAG_COMPOUND);
            for (int j = 0; j < slots.size(); j++) {
                List<AEKey> slot = readKeys(slots.getCompound(j).getList("a", Tag.TAG_COMPOUND));
                if (!slot.isEmpty()) {
                    inputs.add(slot);
                }
            }
            out.add(new Recipe<>(readKeys(tag.getList("o", Tag.TAG_COMPOUND)), inputs));
        }
        return out;
    }

    private static ListTag writeKeys(List<AEKey> keys) {
        ListTag list = new ListTag();
        for (AEKey k : keys) {
            list.add(k.toTagGeneric());
        }
        return list;
    }

    /** Keys of mods that are gone are skipped. */
    private static List<AEKey> readKeys(ListTag list) {
        List<AEKey> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            AEKey k = AEKey.fromTagGeneric(list.getCompound(i));
            if (k != null) {
                out.add(k);
            }
        }
        return out;
    }
}
