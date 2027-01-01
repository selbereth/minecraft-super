package dev.mcbridge;

import com.google.gson.JsonObject;

/**
 * Something the bridge does with the player over one or more ticks. {@link ActionRunner} runs one at a
 * time. Every method is called on the game thread, never from an HTTP thread, and none may block or sleep.
 *
 * <p>An action is made by a factory ({@code PlayerControl.create}, {@code GoTo.create},
 * {@code ScreenControl.create}) that checks all arguments and throws {@link IllegalArgumentException}
 * without changing anything. Then {@link #start}, then {@link #tick} once per client tick, then exactly one
 * {@link #stop}, then {@link #progress} for the reply.
 *
 * <p>The runner already does this, so an action must not: refuse a second action, check the
 * playerControl switch, poll the stop key, set pauseOnLostFocus or inGameHasFocus, reset
 * leftClickCounter, close the pause menu, draw the notice, and end on death or leaving the world.
 */
interface Action {
    /** A short name shown in replies and in game_status. */
    String name();

    /**
     * True if it only makes sense in a world: the runner then refuses to start it with no world or a dead
     * player, closes the pause menu first, and ends it when the world goes away. False for menu input.
     * (The runner ends either kind if the player dies while it runs.)
     */
    default boolean needsWorld() {
        return true;
    }

    /** The most ticks it may run. The runner ends it with "time limit" after this many. */
    int limit();

    /**
     * Called once, before the first tick, after the runner's own checks. May throw
     * {@link IllegalArgumentException} to refuse (the request gets that message); {@link #stop} is then
     * called too.
     */
    void start();

    /**
     * Called at the start of each client tick (ClientTickEvent START), before the game reads input and moves
     * the player. Keys held through {@link HeldKeys} must be re-asserted here, because opening a screen
     * releases them.
     *
     * @return null to go on, or why it ended, for example "finished" or "arrived"
     */
    String tick();

    /**
     * Called in a world just before the player moves, after the game has read the queued input events, which
     * can unpress held keys.
     */
    default void reassert() {}

    /**
     * Releases every key and button it holds. Must be safe to call twice, after a partial start, and with no
     * world or player. Must not throw.
     *
     * @param reason why it ends
     */
    void stop(String reason);

    /**
     * What happened so far. Read while running (for "running" replies) and once after {@link #stop} for the
     * final reply, to which the runner adds "ended" and "running". Must work with no world or player, and
     * return a new object every time.
     */
    JsonObject progress();
}
