package dev.mcbridge.mcp;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.mcbridge.McBridge;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What each tool does. Their names, descriptions and argument schemas are in the resource
 * mcbridge-mcp/tools.json; every tool listed there needs an entry here.
 */
final class Tools {
    interface Tool {
        JsonObject call(JsonObject args) throws IOException;
    }

    private final Map<String, Tool> tools = new LinkedHashMap<>();
    private final JsonArray definitions;
    private final ModClient mod;

    /** @param bridgeDir the instance's mcbridge folder; its parent is the instance */
    Tools(Path bridgeDir) throws IOException {
        definitions = loadDefinitions();
        mod = new ModClient(bridgeDir);
        InstanceFiles files = new InstanceFiles(bridgeDir.toAbsolutePath().getParent());

        tools.put("game_status", a -> status());
        tools.put("get_player_view", a -> mod.get("/player", params(), 10));
        tools.put("get_inventory", a -> mod.get("/inventory", params(), 10));
        tools.put("get_held_item", a -> mod.get("/inventory", params().put("held_only", "1"), 10));
        tools.put("take_screenshot", a -> mod.get("/screenshot", params().copy(a, "width"), 20));
        tools.put("run_command", a -> mod.post("/command", params().copy(a, "command"), 20));
        tools.put("control_player", a -> mod.post("/control", params().put("args", a.toString()), 20));
        tools.put("use_screen", a -> mod.post("/screen", params().put("args", a.toString()), 20));
        tools.put("stop_player", a -> mod.post("/stop", params(), 10));
        tools.put("server_status", a -> mod.get("/server/status", params(), 20));
        tools.put("server_block", a -> mod.get("/server/block",
                params().copy(a, "x", "y", "z", "dimension", "offset"), 20));
        tools.put("server_scan_region", a -> mod.get("/server/region",
                params().copy(a, "x1", "y1", "z1", "x2", "y2", "z2", "dimension",
                        "contents", "per_inventory", "offset"), 20));
        tools.put("move_items", a -> mod.post("/server/move",
                params().copy(a, "moves", "from", "to", "dimension", "dry_run"), 20));
        tools.put("read_log", files::readLog);
        tools.put("list_crash_reports", a -> files.listCrashReports());
        tools.put("read_crash_report", files::readCrashReport);

        List<String> listed = new ArrayList<>();
        for (JsonElement d : definitions) listed.add(d.getAsJsonObject().get("name").getAsString());
        if (listed.size() != tools.size() || !tools.keySet().containsAll(listed)) {
            throw new IllegalStateException("tools.json and the tool table differ");
        }
    }

    JsonArray definitions() {
        return definitions;
    }

    /** The tool with this name, or null. */
    Tool find(String name) {
        return tools.get(name);
    }

    private static JsonArray loadDefinitions() throws IOException {
        try (InputStream in = Tools.class.getResourceAsStream("/mcbridge-mcp/tools.json")) {
            if (in == null) throw new IOException("mcbridge-mcp/tools.json is missing from the jar");
            try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                return new JsonParser().parse(reader).getAsJsonArray();
            }
        }
    }

    private static ModClient.Params params() {
        return new ModClient.Params();
    }

    private JsonObject status() throws IOException {
        JsonObject o = mod.get("/ping", params(), 10);
        JsonElement running = o.get("version");
        if (running != null && !running.getAsString().equals(McBridge.VERSION)) {
            o.addProperty("warning", "This MCP server is version " + McBridge.VERSION + " but the game runs "
                    + running.getAsString() + ". Tell the user to restart Claude.");
        }
        return o;
    }
}
