package com.argutus.races;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * PER-RACE HEIGHTS (1.4.16, Tyler's ruling 2026-12-03): the race -> SCALE
 * mapping is the approved table verbatim, config overrides win when valid,
 * and a player with no race resolves to exactly 1.0 (the removal reset).
 * The Bukkit base-value write in RaceManager.applyAttributes cannot run
 * headless; everything it computes is decided here and pinned by these.
 */
class RaceScaleTest {

    @Test
    void approvedTableVerbatim() {
        assertEquals(0.75, RaceScale.defaultScale(Race.HALFLING), 1e-9);
        assertEquals(0.85, RaceScale.defaultScale(Race.DWARF), 1e-9);
        assertEquals(1.0, RaceScale.defaultScale(Race.HUMAN), 1e-9);
        assertEquals(1.0, RaceScale.defaultScale(Race.VAMPIRE), 1e-9);
        assertEquals(1.0, RaceScale.defaultScale(Race.MERFOLK), 1e-9);
        assertEquals(1.0, RaceScale.defaultScale(Race.TIEFLING), 1e-9);
        assertEquals(1.05, RaceScale.defaultScale(Race.ELF), 1e-9);
        assertEquals(1.1, RaceScale.defaultScale(Race.ORC), 1e-9);
        assertEquals(1.1, RaceScale.defaultScale(Race.DEMON), 1e-9);
        assertEquals(1.1, RaceScale.defaultScale(Race.TREANT), 1e-9);
    }

    @Test
    void unruledRaceStaysVanillaSize() {
        // Aarakocra was not in Tyler's table: no resize.
        assertEquals(1.0, RaceScale.defaultScale(Race.AARAKOCRA), 1e-9);
    }

    @Test
    void noRaceResolvesToExactlyOne() {
        // The reset: race removed (or never picked) restores vanilla size,
        // whatever the config says.
        assertEquals(1.0, RaceScale.defaultScale(null), 1e-9);
        assertEquals(1.0, RaceScale.resolve(null, Double.NaN), 1e-9);
        assertEquals(1.0, RaceScale.resolve(null, 0.75), 1e-9);
        assertEquals(RaceScale.NO_RACE_SCALE, RaceScale.resolve(null, 1.1), 1e-9);
    }

    @Test
    void missingConfigFallsBackToTheTable() {
        // RaceManager reads a missing heights.<race> key as NaN.
        assertEquals(0.75, RaceScale.resolve(Race.HALFLING, Double.NaN), 1e-9);
        assertEquals(1.1, RaceScale.resolve(Race.ORC, Double.NaN), 1e-9);
        assertEquals(1.05, RaceScale.resolve(Race.ELF, Double.NaN), 1e-9);
    }

    @Test
    void invalidConfigFallsBackToTheTable() {
        assertEquals(0.85, RaceScale.resolve(Race.DWARF, 0.0), 1e-9);
        assertEquals(0.85, RaceScale.resolve(Race.DWARF, -1.5), 1e-9);
    }

    @Test
    void validConfigOverridesWin() {
        assertEquals(0.8, RaceScale.resolve(Race.HALFLING, 0.8), 1e-9);
        assertEquals(1.2, RaceScale.resolve(Race.TREANT, 1.2), 1e-9);
        // A config value of exactly 1.0 is a deliberate no-op at vanilla size.
        assertEquals(1.0, RaceScale.resolve(Race.ORC, 1.0), 1e-9);
    }
}
