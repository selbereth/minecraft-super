package com.projectinfinity.ae2statusui.logic;

import org.jetbrains.annotations.Nullable;

/** Compares a GitHub release tag ("v0.2.0") with the installed mod version ("0.1.0"). */
public final class Versions {
    private Versions() {
    }

    /** True only when the tag is a readable dotted version greater than the installed one. */
    public static boolean isNewer(@Nullable String releaseTag, String installed) {
        int[] tag = parse(display(releaseTag));
        int[] have = parse(installed);
        if (tag == null || have == null) {
            return false;
        }
        for (int i = 0; i < Math.max(tag.length, have.length); i++) {
            int a = i < tag.length ? tag[i] : 0;
            int b = i < have.length ? have[i] : 0;
            if (a != b) {
                return a > b;
            }
        }
        return false;
    }

    @Nullable
    public static String display(@Nullable String tag) {
        if (tag == null) {
            return null;
        }
        String t = tag.trim();
        return t.startsWith("v") || t.startsWith("V") ? t.substring(1) : t;
    }

    @Nullable
    private static int[] parse(@Nullable String v) {
        if (v == null || v.isEmpty()) {
            return null;
        }
        String[] parts = v.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return out;
    }
}
