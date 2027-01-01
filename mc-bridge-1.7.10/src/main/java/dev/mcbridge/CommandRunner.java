package dev.mcbridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import cpw.mods.fml.common.eventhandler.EventPriority;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.util.ChatAllowedCharacters;
import net.minecraftforge.client.event.ClientChatReceivedEvent;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Sends a slash command the way the player would by typing it, and collects the chat that follows. The server
 * decides what the player may do. Only slash commands are sent, never chat.
 */
public final class CommandRunner {
    /** The server disconnects a player whose chat line is longer than this. */
    private static final int MAX_LENGTH = 100;
    private static final long REPLY_WAIT_MS = 1500;
    private static final int MAX_LINES = 50;

    private static final Queue<String> LINES = new ConcurrentLinkedQueue<>();
    private static volatile boolean listening;
    /** The runCommands setting in config/mcbridge.cfg. */
    static volatile boolean enabled = true;

    @SubscribeEvent(priority = EventPriority.HIGHEST, receiveCanceled = true)
    public void onChat(ClientChatReceivedEvent event) {
        if (listening && LINES.size() < MAX_LINES) LINES.add(event.message.getUnformattedText());
    }

    /** One command at a time, so that a reply is not credited to another. */
    static synchronized JsonObject run(String command) throws Exception {
        if (!enabled) {
            throw new IllegalArgumentException("running commands is switched off (runCommands in config/mcbridge.cfg)");
        }
        String text = check(command);
        LINES.clear();
        listening = true;
        try {
            BridgeServer.onGameThread(() -> {
                Minecraft mc = Minecraft.getMinecraft();
                if (mc.thePlayer == null) throw new IllegalArgumentException("not in a world");
                McBridge.LOGGER.info("MC Bridge sends command: {}", text);
                mc.thePlayer.sendChatMessage(text);
                return null;
            });
            Thread.sleep(REPLY_WAIT_MS);
        } finally {
            listening = false;
        }
        JsonArray reply = new JsonArray();
        for (String line : LINES) reply.add(new JsonPrimitive(line));
        JsonObject o = new JsonObject();
        o.addProperty("sent", text);
        o.add("chat", reply);
        return o;
    }

    private static String check(String command) {
        String text = command == null ? "" : command.trim();
        if (text.length() < 2 || text.charAt(0) != '/') {
            throw new IllegalArgumentException("only slash commands can be sent");
        }
        if (text.length() > MAX_LENGTH) {
            throw new IllegalArgumentException("a command can be at most " + MAX_LENGTH + " characters");
        }
        for (int i = 0; i < text.length(); i++) {
            if (!ChatAllowedCharacters.isAllowedCharacter(text.charAt(i))) {
                throw new IllegalArgumentException("the command holds a character that chat does not allow");
            }
        }
        return text;
    }
}
