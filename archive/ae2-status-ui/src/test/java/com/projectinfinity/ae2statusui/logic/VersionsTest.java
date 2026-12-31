package com.projectinfinity.ae2statusui.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class VersionsTest {
    @Test
    void releaseTagWithLeadingVIsNewer() {
        assertTrue(Versions.isNewer("v0.2.0", "0.1.0"));
        assertTrue(Versions.isNewer("v0.1.1", "0.1.0"));
        assertTrue(Versions.isNewer("v1.0.0", "0.9.9"));
    }

    @Test
    void comparesNumbersNotText() {
        assertTrue(Versions.isNewer("v0.10.0", "0.9.0"), "10 > 9 even though \"10\" < \"9\" as text");
        assertFalse(Versions.isNewer("v0.9.0", "0.10.0"));
    }

    @Test
    void sameOrOlderIsNotNewer() {
        assertFalse(Versions.isNewer("v0.2.0", "0.2.0"));
        assertFalse(Versions.isNewer("0.2.0", "0.2.0"));
        assertFalse(Versions.isNewer("v0.1.9", "0.2.0"));
    }

    @Test
    void missingPartsCountAsZero() {
        assertFalse(Versions.isNewer("v0.2", "0.2.0"));
        assertTrue(Versions.isNewer("v0.2.1", "0.2"));
    }

    @Test
    void unreadableTagIsNeverNewer() {
        assertFalse(Versions.isNewer("latest", "0.1.0"));
        assertFalse(Versions.isNewer("", "0.1.0"));
        assertFalse(Versions.isNewer(null, "0.1.0"));
    }

    @Test
    void displayStripsTheV() {
        assertEquals("0.2.0", Versions.display("v0.2.0"));
        assertEquals("0.2.0", Versions.display("0.2.0"));
        assertNull(Versions.display(null));
    }
}
