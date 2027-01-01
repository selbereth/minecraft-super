package dev.mcbridge;

import java.lang.reflect.Field;
import java.util.List;

import net.minecraft.nbt.NBTBase;
import net.minecraft.nbt.NBTTagByteArray;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagIntArray;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.nbt.NBTTagString;

/**
 * NBT as text, up to a size. The game's own toString() copies the whole text again at every step, which
 * takes quadratic time on big data, and it cannot stop early.
 */
final class NbtText {
    private static final int MAX_DEPTH = 64;
    private static Field listField;

    private final StringBuilder out = new StringBuilder();
    private final int cap;

    private NbtText(int cap) {
        this.cap = cap;
    }

    /** At most cap + 1 characters: a result longer than cap means that the text was cut. */
    static String write(NBTBase tag, int cap) {
        NbtText text = new NbtText(cap);
        text.tag(tag, 0);
        return text.out.length() > cap ? text.out.substring(0, cap + 1) : text.out.toString();
    }

    private boolean full() {
        return out.length() > cap;
    }

    private void text(String s) {
        if (!full()) out.append(s, 0, Math.min(s.length(), cap + 1 - out.length()));
    }

    private void tag(NBTBase tag, int depth) {
        if (full()) return;
        if (depth > MAX_DEPTH) {
            text("...");
        } else if (tag instanceof NBTTagCompound) {
            NBTTagCompound compound = (NBTTagCompound) tag;
            text("{");
            for (Object key : compound.func_150296_c()) {
                if (full()) return;
                text((String) key);
                text(":");
                tag(compound.getTag((String) key), depth + 1);
                text(",");
            }
            text("}");
        } else if (tag instanceof NBTTagList) {
            text("[");
            int i = 0;
            for (Object element : elements((NBTTagList) tag)) {
                if (full()) return;
                text(i++ + ":");
                tag((NBTBase) element, depth + 1);
                text(",");
            }
            text("]");
        } else if (tag instanceof NBTTagString) {
            text("\"");
            text(((NBTTagString) tag).func_150285_a_());
            text("\"");
        } else if (tag instanceof NBTTagByteArray) {
            text("[" + ((NBTTagByteArray) tag).func_150292_c().length + " bytes]");
        } else if (tag instanceof NBTTagIntArray) {
            text("[");
            for (int value : ((NBTTagIntArray) tag).func_150302_c()) {
                if (full()) return;
                text(value + ",");
            }
            text("]");
        } else {
            text(tag.toString()); // a single number
        }
    }

    /** The game gives no way to read a list of any type, so take its only List field, whatever it is named. */
    private static List<?> elements(NBTTagList list) {
        try {
            if (listField == null) {
                for (Field field : NBTTagList.class.getDeclaredFields()) {
                    if (List.class.isAssignableFrom(field.getType())) {
                        field.setAccessible(true);
                        listField = field;
                    }
                }
            }
            return (List<?>) listField.get(list);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
