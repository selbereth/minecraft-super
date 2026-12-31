package com.projectinfinity.ae2statusui.logic;

/** What one ME Requester row is doing, worked out from the raw facts the server sends. */
public enum RequesterStatus {
    OFFLINE("Offline"),
    CRAFTING("Crafting"),
    EXPORTING("Exporting"),
    OFF("Off"),
    CHECKING("Checking"),
    STOCKED("Stocked"),
    NO_PATTERN("No pattern"),
    MISSING("Missing"),
    NO_FREE_CPU("No free CPU"),
    CPU_TOO_SMALL("CPU too small"),
    CALCULATING("Calculating"),
    WAITING("Waiting");

    /** The server only sends what a calculation was missing while the record is younger than this. */
    public static final long MISSING_FRESH_MS = 60_000;
    /** The same for a failed job submit. */
    public static final long SUBMIT_FRESH_MS = 30_000;
    /** A calculation running longer than this shows as Calculating even with an older failure on record. */
    private static final long LONG_CALC_MS = 5_000;
    private static final long SLOW_CALC_MS = 30_000;

    /** ME Requester's own request status, in its order. */
    public enum Raw {
        IDLE, MISSING, REQUEST, PLAN, LINK, EXPORT;

        public static Raw of(int ordinal) {
            return ordinal >= 0 && ordinal < values().length ? values()[ordinal] : IDLE;
        }

        /** A job is running or its result is being stored: the request must not be removed. */
        public boolean locked() {
            return this == LINK || this == EXPORT;
        }

        boolean calculating() {
            return this == REQUEST || this == PLAN;
        }
    }

    /** Why AE2 last refused to start the job. */
    public enum Submit {
        NONE, NO_CPU, CPU_TOO_SMALL;

        public static Submit of(int ordinal) {
            return ordinal >= 0 && ordinal < values().length ? values()[ordinal] : NONE;
        }
    }

    private final String text;

    RequesterStatus(String text) {
        this.text = text;
    }

    /**
     * First match wins.
     *
     * @param online  the requester's node is active
     * @param stock   amount in the network, -1 if not known yet
     * @param missing a fresh record of a calculation that was missing items
     * @param calcMs  how long the current calculation has run, 0 if not known
     */
    public static RequesterStatus of(boolean online, boolean on, Raw raw, long stock, long keep,
                                     boolean craftableOrEmitable, boolean missing, Submit submit, long calcMs) {
        if (!online) {
            return OFFLINE;
        }
        if (raw == Raw.LINK) {
            return CRAFTING;
        }
        if (raw == Raw.EXPORT) {
            return EXPORTING;
        }
        if (!on && !raw.calculating()) {
            return OFF;
        }
        if (stock < 0) {
            return CHECKING;
        }
        if (raw == Raw.IDLE && stock >= keep) {
            return STOCKED;
        }
        if (stock < keep && !craftableOrEmitable) {
            return NO_PATTERN;
        }
        boolean longCalc = raw.calculating() && calcMs > LONG_CALC_MS;
        if (!longCalc) {
            if (raw == Raw.MISSING || missing) {
                return MISSING;
            }
            if (submit == Submit.NO_CPU) {
                return NO_FREE_CPU;
            }
            if (submit == Submit.CPU_TOO_SMALL) {
                return CPU_TOO_SMALL;
            }
        }
        return raw.calculating() ? CALCULATING : WAITING;
    }

    /** Whether the row belongs under the Problems chip. */
    public boolean problem(long calcMs) {
        return switch (this) {
            case OFFLINE, NO_PATTERN, MISSING, NO_FREE_CPU, CPU_TOO_SMALL -> true;
            case CALCULATING -> calcMs > SLOW_CALC_MS;
            default -> false;
        };
    }

    /** The status column's text. */
    public String label(boolean on, long calcMs) {
        if (this == CRAFTING && !on) {
            return "Crafting (off)";
        }
        if (this == CALCULATING && calcMs > 0) {
            return text + " " + calcMs / 1000 + "s";
        }
        return text;
    }
}
