package com.projectinfinity.ae2statusui.logic;

/**
 * Why a scheduled craft has not been sent to a machine. Declared from closest to working to furthest: when an item
 * has several patterns or providers, the one with the lowest ordinal is reported. Sent over the network by ordinal,
 * so only add new values at the end of a release if older clients may still be connected.
 */
public enum PushWhy {
    READY("Ready, not sent yet",
            "The ingredients are here and the machine looks able to take them. It may be waiting its turn: the CPU sends only so many crafts at once, and none without power."),
    BUSY("Machine busy",
            "The ingredients are here. The machine says it is busy; it will be sent when it is free."),
    CLEARING("Machine full (part sent)",
            "Part of a batch went in; the provider is still holding the rest because it did not fit in the machine."),
    NOT_EMPTY("Machine not empty",
            "Blocking mode is on and the machine still has pattern ingredients in it. It is sent once the machine has used them up."),
    WONT_TAKE("Machine won't take it",
            "The machine has no room for, or does not accept, one of the ingredients."),
    LOCKED_RESULT("Locked: waiting for result",
            "The provider is locked until the result of its last craft comes back to it."),
    LOCKED_REDSTONE("Locked: redstone",
            "The provider's lock setting is waiting for a redstone signal change."),
    NO_MACHINE("No machine at provider",
            "There is nothing next to the pattern provider that can take the ingredients."),
    OFFLINE("Provider offline",
            "The pattern provider has no power or channel, or its chunk is not loaded."),
    UNCHECKED("Can't check this provider",
            "The ingredients are here, but this kind of pattern provider cannot be looked into, so its machine has not been checked."),
    MISSING_INPUT("Missing ingredient",
            "The crafting CPU does not hold enough of an ingredient for even one craft."),
    NO_PROVIDER("No pattern provider",
            "No provider on the network offers this pattern any more. The pattern may have been removed or its provider broken.");

    private final String label;
    private final String hint;

    PushWhy(String label, String hint) {
        this.label = label;
        this.hint = hint;
    }

    public String label() {
        return label;
    }

    public String hint() {
        return hint;
    }

    /** True if this clears up by itself while the machine keeps working. */
    public boolean passing() {
        return this == READY || this == BUSY;
    }

    /**
     * True if a row with these counts should show this reason in place of its guessed status. A craft that was only
     * partly sent counts as out in the machine, so CLEARING shows even then; the other reasons only when nothing is
     * out. Not while the row changed in the last few seconds (watched: a change has really been seen).
     */
    public boolean showsOnRow(long active, long pending, boolean watched, long sinceChangeMs) {
        if (watched && sinceChangeMs < Stall.GREEN_MS) {
            return false;
        }
        return this == CLEARING ? active > 0 || pending > 0 : active == 0 && pending > 0;
    }

    /** The better (closer to working) of the two; either may be null. */
    public static PushWhy best(PushWhy a, PushWhy b) {
        if (a == null) {
            return b;
        }
        return b == null || a.ordinal() <= b.ordinal() ? a : b;
    }

    /** Null for a value this version does not know. */
    public static PushWhy byId(int id) {
        PushWhy[] all = values();
        return id >= 0 && id < all.length ? all[id] : null;
    }
}
