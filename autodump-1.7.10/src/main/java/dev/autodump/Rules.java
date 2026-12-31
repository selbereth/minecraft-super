package dev.autodump;

import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;

/** Which items go where. The client reads these from its config and sends them to a server that has the mod. */
class Rules {

    int range;
    boolean includeHotbar;
    boolean matchDamage;
    boolean matchNbt;
    Set<String> ignoreDamage;
    Set<String> ignoreNbt;
    Set<String> neverDump;

    private static String id(ItemStack stack) {
        return String.valueOf(Item.itemRegistry.getNameForObject(stack.getItem()));
    }

    boolean keeps(ItemStack stack) {
        return neverDump.contains(id(stack));
    }

    boolean matches(ItemStack mine, ItemStack stored) {
        if (mine.getItem() != stored.getItem()) return false;
        String id = id(mine);
        if (matchDamage && !ignoreDamage.contains(id) && mine.getItemDamage() != stored.getItemDamage()) return false;
        return !matchNbt || ignoreNbt.contains(id) || ItemStack.areItemStackTagsEqual(mine, stored);
    }
}
