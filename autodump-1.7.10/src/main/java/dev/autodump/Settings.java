package dev.autodump;

import java.io.File;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import net.minecraftforge.common.config.Configuration;

import org.lwjgl.input.Keyboard;

/** config/autodump.cfg, read again on every key press so edits apply without a restart. */
final class Settings extends Rules {

    final int ctrlKey;

    Settings(File file) {
        Configuration config = new Configuration(file);
        config.load();
        range = config.getInt("range", "general", 3, 1, 20,
            "How many blocks away to look for chests. Unless the server also has this mod, only chests within about 8"
                + " blocks can be opened.");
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
}
