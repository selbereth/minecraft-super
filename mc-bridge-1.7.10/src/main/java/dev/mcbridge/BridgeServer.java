package dev.mcbridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.Display;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Callable;

/**
 * Local HTTP endpoint for the MCP bridge. Loopback only, bearer-token protected. Every route only
 * reads, except /command (see {@link CommandRunner}), /server/move, and /control, /screen and /stop (see
 * {@link ActionRunner}). Every touch of game state is queued onto the game thread.
 */
public final class BridgeServer {
    private static final int FIRST_PORT = 25599;
    private static final int LAST_PORT = 25609;
    private static final long MAIN_THREAD_TIMEOUT_MS = 3000;
    private static final int MAX_BODY_BYTES = 256 * 1024;

    private static HttpServer server;
    private static Path dir;
    private static String token;

    private BridgeServer() {}

    public static synchronized void start(Path game) throws IOException {
        if (server != null) return;
        dir = game.resolve("mcbridge");
        Files.createDirectories(dir);
        token = loadOrCreateToken(dir.resolve("token.txt"));

        HttpServer s = null;
        int port = -1;
        for (int p = FIRST_PORT; p <= LAST_PORT && s == null; p++) {
            try {
                // Explicit IPv4 loopback so the address matches what the log says.
                s = HttpServer.create(new InetSocketAddress(InetAddress.getByAddress(new byte[] {127, 0, 0, 1}), p), 0);
                port = p;
            } catch (IOException ignored) {
                // port busy, try the next one
            }
        }
        if (s == null) {
            McBridge.LOGGER.error("MC Bridge: no free port in {}-{}; bridge disabled", FIRST_PORT, LAST_PORT);
            return;
        }
        s.createContext("/", BridgeServer::handle);
        // Unbounded, so that stop_player is never queued behind requests that wait for an action.
        s.setExecutor(Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "mcbridge-http");
            t.setDaemon(true);
            return t;
        }));
        s.start();
        server = s;

        JsonObject info = new JsonObject();
        info.addProperty("port", port);
        info.addProperty("pid", ProcessHandle.current().pid());
        Files.writeString(dir.resolve("info.json"), info.toString(), StandardCharsets.UTF_8);
        McBridge.LOGGER.info("MC Bridge listening on 127.0.0.1:{} Create mcbridge/DISABLE to switch it off.", port);
    }

    private static String loadOrCreateToken(Path file) throws IOException {
        if (Files.exists(file)) {
            String t = Files.readString(file, StandardCharsets.UTF_8).trim();
            if (t.length() >= 32) return t;
        }
        byte[] raw = new byte[24];
        new SecureRandom().nextBytes(raw);
        StringBuilder sb = new StringBuilder();
        for (byte b : raw) sb.append(String.format("%02x", b));
        Files.writeString(file, sb.toString(), StandardCharsets.UTF_8);
        return sb.toString();
    }

    private static void handle(HttpExchange ex) throws IOException {
        try {
            if (Files.exists(dir.resolve("DISABLE"))) {
                send(ex, 503, error("MC Bridge is switched off (mcbridge/DISABLE exists)"));
                return;
            }
            String auth = ex.getRequestHeaders().getFirst("Authorization");
            byte[] given = auth == null ? new byte[0] : auth.getBytes(StandardCharsets.UTF_8);
            byte[] want = ("Bearer " + token).getBytes(StandardCharsets.UTF_8);
            if (!MessageDigest.isEqual(given, want)) {
                send(ex, 401, error("unauthorized"));
                return;
            }
            Map<String, String> q = parseQuery(ex.getRequestURI().getRawQuery());
            String path = ex.getRequestURI().getPath();
            JsonObject out;
            switch (path) {
                case "/ping" -> out = onGameThread(BridgeServer::status);
                case "/player" -> out = onGameThread(GameReader::player);
                case "/inventory" -> out = onGameThread(() -> GameReader.inventory(q.containsKey("held_only")));
                case "/screenshot" -> out = ScreenCapture.take(q);
                case "/control" -> out = control(toolArgs(ex));
                case "/screen" -> {
                    JsonObject args = toolArgs(ex);
                    out = ActionRunner.run(() -> ScreenControl.create(args));
                }
                case "/stop" -> {
                    requirePost(ex);
                    out = ActionRunner.stopByRequest();
                }
                case "/command" -> {
                    if (!ex.getRequestMethod().equals("POST")) throw new IllegalArgumentException("use POST");
                    byte[] body = ex.getRequestBody().readNBytes(MAX_BODY_BYTES);
                    out = CommandRunner.run(parseQuery(new String(body, StandardCharsets.UTF_8)).get("command"));
                }
                case "/server/move" -> {
                    if (!ex.getRequestMethod().equals("POST")) throw new IllegalArgumentException("use POST");
                    byte[] body = ex.getRequestBody().readNBytes(MAX_BODY_BYTES);
                    out = ServerBridge.read("move", parseQuery(new String(body, StandardCharsets.UTF_8)));
                }
                case "/server/status" -> out = ServerBridge.read("status", q);
                case "/server/block" -> out = ServerBridge.read("block", q);
                case "/server/region" -> out = ServerBridge.read("region", q);
                default -> {
                    send(ex, 404, error("unknown endpoint " + path));
                    return;
                }
            }
            out.addProperty("ok", true);
            send(ex, 200, out);
        } catch (IllegalArgumentException e) {
            send(ex, 400, error(e.getMessage()));
        } catch (java.util.concurrent.TimeoutException e) {
            // Expected while a world is loading or the client is frozen; not worth a stack trace.
            send(ex, 503, error("game busy: the client main thread did not answer in 3s (is a world loading?)"));
        } catch (Throwable t) {
            McBridge.LOGGER.warn("MC Bridge request failed", t);
            send(ex, 500, error(t.getClass().getSimpleName() + ": " + t.getMessage()));
        } finally {
            ex.close();
        }
    }

    private static JsonObject control(JsonObject args) throws Exception {
        if (Args.bool(args, "wait", false)) {
            if (args.entrySet().size() > 1) throw new IllegalArgumentException("give wait alone");
            return ActionRunner.await();
        }
        if (Args.has(args, "go_to")) {
            if (args.entrySet().size() > 1) throw new IllegalArgumentException("give go_to alone");
            return ActionRunner.run(() -> GoTo.create(Args.object(args, "go_to")));
        }
        return ActionRunner.run(() -> PlayerControl.create(args));
    }

    private static void requirePost(HttpExchange ex) {
        if (!ex.getRequestMethod().equals("POST")) throw new IllegalArgumentException("use POST");
    }

    /** The tool's arguments, sent as one JSON object in the form field "args". */
    private static JsonObject toolArgs(HttpExchange ex) throws IOException {
        requirePost(ex);
        byte[] body = ex.getRequestBody().readNBytes(MAX_BODY_BYTES);
        String text = parseQuery(new String(body, StandardCharsets.UTF_8)).get("args");
        if (text == null) return new JsonObject();
        try {
            return new JsonParser().parse(text).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("the arguments are not a JSON object");
        }
    }

    private static JsonObject status() {
        Minecraft mc = Minecraft.getMinecraft();
        JsonObject o = new JsonObject();
        o.add("version", new JsonPrimitive(McBridge.VERSION));
        o.add("minecraft", new JsonPrimitive("1.7.10"));
        o.addProperty("in_world", mc.theWorld != null && mc.thePlayer != null);
        o.addProperty("screen", mc.currentScreen == null ? null : mc.currentScreen.getClass().getName());
        o.addProperty("window_focused", Display.isActive());
        o.addProperty("player_control", ActionRunner.enabled);
        o.addProperty("running", ActionRunner.running());
        return o;
    }

    /** Run a read on the game thread and wait for it, with a timeout. */
    static <T> T onGameThread(Callable<T> read) throws Exception {
        FutureTask<T> task = new FutureTask<>(read);
        ClientBridge.onGameThread(task);
        try {
            return task.get(MAIN_THREAD_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IllegalArgumentException iae) throw iae;
            throw e;
        } finally {
            task.cancel(false); // a read nobody waits for is not run later
        }
    }

    private static JsonObject error(String msg) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", false);
        o.addProperty("error", msg == null ? "error" : msg);
        return o;
    }

    private static void send(HttpExchange ex, int code, JsonObject body) throws IOException {
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json; charset=utf-8");
        ex.sendResponseHeaders(code, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static Map<String, String> parseQuery(String raw) {
        Map<String, String> m = new HashMap<>();
        if (raw == null || raw.isEmpty()) return m;
        for (String pair : raw.split("&")) {
            int i = pair.indexOf('=');
            String k = i < 0 ? pair : pair.substring(0, i);
            String v = i < 0 ? "" : pair.substring(i + 1);
            m.put(URLDecoder.decode(k, StandardCharsets.UTF_8), URLDecoder.decode(v, StandardCharsets.UTF_8));
        }
        return m;
    }
}
