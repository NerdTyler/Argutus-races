package com.argutus.races;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MOVEMENT-SPEED CAP (SPEC design default, balance-audit E8): the ceiling
 * binds the total movement-speed modifier ArgutusRaces applies through its
 * own attribute write — and nothing outside that write.
 */
class SpeedCapTest {

    @Test
    void currentRaceTermsPassUnderTheDefaultCap() {
        // No current race changes behaviour at the design-default cap 0.10:
        // Elf +0.10 sits exactly at the ceiling, Dwarf -0.08 passes through.
        assertEquals(0.10, SpeedCap.clampRacesSpeedModifier(0.10, 0.10), 1e-9);
        assertEquals(-0.08, SpeedCap.clampRacesSpeedModifier(-0.08, 0.10), 1e-9);
        assertEquals(0.0, SpeedCap.clampRacesSpeedModifier(0.0, 0.10), 1e-9);
    }

    @Test
    void overCapTermsAreClampedToTheCeiling() {
        assertEquals(0.10, SpeedCap.clampRacesSpeedModifier(0.25, 0.10), 1e-9);
        assertEquals(0.10, SpeedCap.clampRacesSpeedModifier(1.0, 0.10), 1e-9);
        // A raised config ceiling raises the bound, never the raw term.
        assertEquals(0.15, SpeedCap.clampRacesSpeedModifier(0.15, 0.20), 1e-9);
        assertEquals(0.20, SpeedCap.clampRacesSpeedModifier(0.30, 0.20), 1e-9);
    }

    @Test
    void capIsACeilingNotABand() {
        // Negative modifiers are never floored by the cap.
        assertEquals(-0.50, SpeedCap.clampRacesSpeedModifier(-0.50, 0.10), 1e-9);
        // A non-positive cap means no positive Races speed term at all.
        assertEquals(0.0, SpeedCap.clampRacesSpeedModifier(0.10, 0.0), 1e-9);
        assertEquals(0.0, SpeedCap.clampRacesSpeedModifier(0.10, -0.05), 1e-9);
    }
}
