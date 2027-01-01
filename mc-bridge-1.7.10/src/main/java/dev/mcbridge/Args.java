package dev.mcbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Reads tool arguments. A missing or null optional value gives the fallback; a wrong type throws
 * {@link IllegalArgumentException}. Only what the game's old Gson has.
 */
final class Args {
    private Args() {}

    static boolean has(JsonObject o, String name) {
        JsonElement e = o.get(name);
        return e != null && !e.isJsonNull();
    }

    /** A required finite number. */
    static double number(JsonObject o, String name) {
        JsonElement e = require(o, name);
        if (e.isJsonPrimitive()) {
            try {
                double d = Double.parseDouble(e.getAsString().trim());
                if (!Double.isNaN(d) && !Double.isInfinite(d)) return d;
            } catch (NumberFormatException ignored) {
                // reported below
            }
        }
        throw new IllegalArgumentException(name + " must be a number");
    }

    static double number(JsonObject o, String name, double fallback) {
        return has(o, name) ? number(o, name) : fallback;
    }

    /** A required whole number from min to max. */
    static int integer(JsonObject o, String name, int min, int max) {
        double d = number(o, name);
        if (d != Math.rint(d) || d < min || d > max) {
            throw new IllegalArgumentException(name + " must be a whole number from " + min + " to " + max);
        }
        return (int) d;
    }

    static int integer(JsonObject o, String name, int min, int max, int fallback) {
        return has(o, name) ? integer(o, name, min, max) : fallback;
    }

    static boolean bool(JsonObject o, String name, boolean fallback) {
        if (!has(o, name)) return fallback;
        String s = string(o, name);
        if (s.equals("true")) return true;
        if (s.equals("false")) return false;
        throw new IllegalArgumentException(name + " must be true or false");
    }

    /** A required string (a number or boolean is given as its text). */
    static String string(JsonObject o, String name) {
        JsonElement e = require(o, name);
        if (!e.isJsonPrimitive()) throw new IllegalArgumentException(name + " must be a string");
        return e.getAsString();
    }

    static JsonObject object(JsonObject o, String name) {
        JsonElement e = require(o, name);
        if (!e.isJsonObject()) throw new IllegalArgumentException(name + " must be an object");
        return e.getAsJsonObject();
    }

    /** The list, or an empty one if absent. */
    static JsonArray array(JsonObject o, String name) {
        if (!has(o, name)) return new JsonArray();
        JsonElement e = o.get(name);
        if (!e.isJsonArray()) throw new IllegalArgumentException(name + " must be a list");
        return e.getAsJsonArray();
    }

    private static JsonElement require(JsonObject o, String name) {
        if (!has(o, name)) throw new IllegalArgumentException("missing argument: " + name);
        return o.get(name);
    }
}
