package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;

class MissingSeenTest {
    private static final long MINUTE = 60_000_000_000L;

    @Test
    void aRepeatedFailureIsNamedOnceEveryTenMinutes() {
        MissingSeen seen = new MissingSeen();
        assertTrue(seen.isNews("singularity by requester", Set.of("extreme_ingot"), 0));
        assertFalse(seen.isNews("singularity by requester", Set.of("extreme_ingot"), 9 * MINUTE));
        assertTrue(seen.isNews("singularity by requester", Set.of("extreme_ingot"), 10 * MINUTE));
    }

    @Test
    void anotherItemOrAnotherMissingSetIsNamedAtOnce() {
        MissingSeen seen = new MissingSeen();
        assertTrue(seen.isNews("singularity by requester", Set.of("extreme_ingot"), 0));
        assertTrue(seen.isNews("prediction by requester", Set.of("extreme_ingot"), 1));
        assertTrue(seen.isNews("singularity by requester", Set.of("boron_block"), 2));
        // Back to the first set: already named a moment ago.
        assertFalse(seen.isNews("singularity by requester", Set.of("extreme_ingot"), 3));
    }
}
