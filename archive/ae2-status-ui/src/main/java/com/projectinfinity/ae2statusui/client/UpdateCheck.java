package com.projectinfinity.ae2statusui.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.projectinfinity.ae2statusui.Ae2StatusUi;
import com.projectinfinity.ae2statusui.logic.Versions;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import net.minecraftforge.fml.ModList;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Asks GitHub once per game session whether a newer release of this mod exists.
 * Runs the first time the status screen opens; any failure (offline, rate limit) just means no banner.
 */
public final class UpdateCheck {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Opened when the banner is clicked. A fixed address, never one taken from the response. */
    public static final String DOWNLOAD_URL = "https://github.com/moerderin/ae2-status-ui/releases/latest";
    private static final String API_URL = "https://api.github.com/repos/moerderin/ae2-status-ui/releases/latest";

    private static boolean started;
    @Nullable
    private static volatile String newerVersion;
    private static volatile boolean dismissed;

    private UpdateCheck() {
    }

    public static String installedVersion() {
        return ModList.get().getModContainerById(Ae2StatusUi.MOD_ID)
                .map(c -> c.getModInfo().getVersion().toString())
                .orElse("0");
    }

    /** Starts the background check if it hasn't run this session. Call on the render thread. */
    static void start() {
        if (started) {
            return;
        }
        started = true;
        String installed = installedVersion();
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        HttpRequest req = HttpRequest.newBuilder(URI.create(API_URL))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "ae2statusui/" + installed)
                .GET()
                .build();
        client.sendAsync(req, HttpResponse.BodyHandlers.ofString()).thenAccept(resp -> {
            if (resp.statusCode() != 200) {
                LOGGER.info("[ae2statusui] update check: GitHub answered {}", resp.statusCode());
                return;
            }
            JsonObject json = JsonParser.parseString(resp.body()).getAsJsonObject();
            String tag = json.has("tag_name") && !json.get("tag_name").isJsonNull() ? json.get("tag_name").getAsString() : null;
            if (Versions.isNewer(tag, installed)) {
                newerVersion = Versions.display(tag);
                LOGGER.info("[ae2statusui] update check: {} available (installed {})", newerVersion, installed);
            } else {
                LOGGER.info("[ae2statusui] update check: up to date (latest release {}, installed {})", tag, installed);
            }
        }).exceptionally(e -> {
            LOGGER.info("[ae2statusui] update check failed: {}", e.toString());
            return null;
        });
    }

    /** The newer release's version, or null when up to date, unknown, or the banner was closed. */
    @Nullable
    static String bannerVersion() {
        return dismissed ? null : newerVersion;
    }

    /** Hides the banner until the game restarts. */
    static void dismiss() {
        dismissed = true;
    }
}
