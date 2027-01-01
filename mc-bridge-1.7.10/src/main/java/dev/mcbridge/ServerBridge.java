package dev.mcbridge;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.util.MovingObjectPosition;

/** Client side of the optional server mod. Called from the HTTP thread. */
final class ServerBridge {
    private static final long REPLY_WAIT_MS = 5000;
    private static final AtomicInteger NEXT_ID = new AtomicInteger();

    private ServerBridge() {}

    static JsonObject read(String op, Map<String, String> q) throws Exception {
        if (Net.serverVersion == null) {
            JsonObject o = new JsonObject();
            o.addProperty("available", false);
            o.addProperty("note", "This server does not have the MC Bridge mod. The other tools still work.");
            return o;
        }
        if (op.equals("move") && olderThanMove(Net.serverVersion)) {
            throw new IllegalArgumentException("the server has MC Bridge " + Net.serverVersion
                    + "; move_items needs 0.4.0 or newer on it");
        }
        JsonObject args = new JsonObject();
        q.forEach(args::addProperty);
        if (op.equals("block") && !args.has("x") && !args.has("y") && !args.has("z")) {
            JsonObject at = BridgeServer.onGameThread(ServerBridge::crosshair);
            at.entrySet().forEach(e -> args.add(e.getKey(), e.getValue()));
        }
        // The server would drop the connection over a longer packet.
        if (args.toString().getBytes(StandardCharsets.UTF_8).length > Net.MAX_REQUEST_BYTES) {
            throw new IllegalArgumentException("arguments too long");
        }
        int id = NEXT_ID.incrementAndGet();
        CompletableFuture<String> reply = new CompletableFuture<>();
        Net.PENDING.put(id, reply);
        try {
            BridgeServer.onGameThread(() -> {
                Net.CHANNEL.sendToServer(new Net.Request(id, op, args.toString()));
                return null;
            });
            JsonObject o = new JsonParser().parse(reply.get(REPLY_WAIT_MS, TimeUnit.MILLISECONDS)).getAsJsonObject();
            if (!o.get("ok").getAsBoolean()) throw new IllegalArgumentException(o.get("error").getAsString());
            o.addProperty("available", true);
            return o;
        } catch (TimeoutException e) {
            throw new IllegalArgumentException("the server did not answer in 5s (is a single-player game paused?)"
                    + (op.equals("move") ? ". The moves may still happen: read the chests before trying again" : ""));
        } finally {
            Net.PENDING.remove(id);
        }
    }

    private static boolean olderThanMove(String version) {
        String[] parts = version.split("[.]");
        try {
            return parts.length > 1 && Integer.parseInt(parts[0]) == 0 && Integer.parseInt(parts[1]) < 4;
        } catch (NumberFormatException e) {
            return false; // let the server answer for itself
        }
    }

    private static JsonObject crosshair() {
        MovingObjectPosition hit = Minecraft.getMinecraft().objectMouseOver;
        if (hit == null || hit.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
            throw new IllegalArgumentException("give x, y, z or look at a block");
        }
        JsonObject o = new JsonObject();
        o.addProperty("x", hit.blockX);
        o.addProperty("y", hit.blockY);
        o.addProperty("z", hit.blockZ);
        return o;
    }
}
