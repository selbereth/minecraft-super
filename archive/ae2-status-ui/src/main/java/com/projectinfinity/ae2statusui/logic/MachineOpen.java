package com.projectinfinity.ae2statusui.logic;

/**
 * Decides whether L may open the target machine's GUI with a normal right-click. A right-click uses the held item
 * when the block does not consume it, so this only happens with an empty main hand (or an empty hotbar slot
 * selected for the click), never while sneaking, only for exactly one target, and only within the server's reach.
 */
public final class MachineOpen {
    /**
     * Server rule (Forge 47.4.28, ServerGamePacketListenerImpl.handleUseItemOn): the player's eye must be within
     * blockReach + 1.5 of the block centre (squared distance comparison). We stay this much inside it.
     */
    public static final double SERVER_PADDING = 1.5;
    public static final double CLIENT_SAFETY = 0.5;

    public enum Kind {
        /** Click with the already selected, empty main hand. */
        OPEN_MAIN_HAND,
        /** Select an empty hotbar slot, click, select the old slot again. */
        OPEN_WITH_SLOT,
        /** Highlight only; nothing is clicked. */
        NONE
    }

    public enum Reason {
        NONE,
        NOT_ONE_TARGET,
        OUT_OF_RANGE,
        SNEAKING,
        NO_EMPTY_HOTBAR_SLOT
    }

    public record Decision(Kind kind, int slot, Reason reason) {
        static Decision none(Reason reason) {
            return new Decision(Kind.NONE, -1, reason);
        }
    }

    private MachineOpen() {
    }

    /** Eye-to-centre distance check with a margin so the server never rejects the click. */
    public static boolean inRange(double eyeToCentreSq, double blockReach) {
        double r = blockReach + SERVER_PADDING - CLIENT_SAFETY;
        return eyeToCentreSq <= r * r;
    }

    /**
     * @param hotbarEmpty whether each hotbar slot (0-8) is empty
     * @param selected    the selected hotbar slot
     */
    public static Decision decide(int targetCount, boolean inRange, boolean sneaking, boolean[] hotbarEmpty,
                                  int selected) {
        if (targetCount != 1) {
            return Decision.none(Reason.NOT_ONE_TARGET);
        }
        if (!inRange) {
            return Decision.none(Reason.OUT_OF_RANGE);
        }
        if (sneaking) {
            return Decision.none(Reason.SNEAKING);
        }
        if (hotbarEmpty[selected]) {
            return new Decision(Kind.OPEN_MAIN_HAND, selected, Reason.NONE);
        }
        // Nearest empty slot after the selected one, wrapping around.
        for (int i = 1; i < hotbarEmpty.length; i++) {
            int slot = (selected + i) % hotbarEmpty.length;
            if (hotbarEmpty[slot]) {
                return new Decision(Kind.OPEN_WITH_SLOT, slot, Reason.NONE);
            }
        }
        return Decision.none(Reason.NO_EMPTY_HOTBAR_SLOT);
    }
}
