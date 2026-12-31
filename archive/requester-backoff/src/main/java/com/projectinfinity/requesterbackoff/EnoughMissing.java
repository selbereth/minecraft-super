package com.projectinfinity.requesterbackoff;

/** Unwinds AE2's "list what is missing" pass once it has listed enough. */
public final class EnoughMissing extends RuntimeException {
    public static final int LIMIT = 5;

    public EnoughMissing() {
        super(null, null, false, false);
    }
}
