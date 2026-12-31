package dev.autodump;

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.config.Configuration;

import org.lwjgl.input.Keyboard;

/** config/autodump.cfg, read again on every key press so edits apply without a restart. */
final class Settings {

    final int range;
    final boolean includeHotbar;
    final int ctrlKey;
    private final boolean matchDamage;
    private final boolean matchNbt;
    private final Set<String> ignoreDamage;
    private final Set<String> ignoreNbt;
    private final Set<String> neverDump;

    Settings(File file) {
        Configuration config = new Configuration(file);
        config.load();
        range = config.getInt("range", "general", 3, 1, 20,
            "How many blocks away to look for chests. The game only lets you open a chest within about 8 blocks,"
                + " so farther ones are reported and skipped.");
        includeHotbar = config.getBoolean("includeHotbar", "general", true, "Also dump the hotbar.");
        ctrlKey = Keyboard.getKeyIndex(config.getString("ctrlKey", "general", "Q",
            "Hold Ctrl and press this key to dump. NONE turns the shortcut off.").trim().toUpperCase(Locale.ROOT));
        matchDamage = config.getBoolean("matchDamage", "matching", true,
            "The chest must hold the same variant (damage value). GregTech materials differ only by this.");
        matchNbt = config.getBoolean("matchNbt", "matching", true,
            "The chest must hold an item with the same extra data (NBT).");
        ignoreDamage = list(config, "ignoreDamageFor",
            "Items that match whatever their damage value, one id per line, such as minecraft:bow");
        ignoreNbt = list(config, "ignoreNbtFor", "Items that match whatever their NBT, one id per line.");
        neverDump = list(config, "neverDump", "Items that always stay in your inventory, one id per line.");
        if (config.hasChanged()) config.save();
    }

    private static Set<String> list(Configuration config, String key, String comment) {
        String[] values = config.getStringList(key, "matching", new String[0], comment);
        Set<String> set = new HashSet<String>();
        for (String value : Arrays.asList(values)) set.add(value.trim());
        return set;
    }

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
