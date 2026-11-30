package com.argutus.races;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RaceManagerPermanenceTest {

    // ---------------------------------------------------- audit V1 (1.4.7)
    //
    // The permanence rule: "choices are permanent" used to live only in
    // the text leg's stage/confirm checks, and the GUI confirm click
    // walked straight past it into an unguarded setRace. The rule now
    // lives in RaceManager.raceChoiceOpen — the predicate setRace itself
    // consults — so every leg inherits it. These tests pin the rule.

    @Test
    void firstPickIsOpen() {
        assertTrue(RaceManager.raceChoiceOpen(false, false));
        assertTrue(RaceManager.raceChoiceOpen(false, true));
    }

    @Test
    void settledRaceSurvivesPickerConfirm() {
        // A player with a settled race and no owed base choice opens
        // /race menu, clicks a different race, clicks CONFIRM: setRace
        // must refuse, because this predicate is false.
        assertFalse(RaceManager.raceChoiceOpen(true, false));
    }

    @Test
    void owedBaseChoiceStaysOpen() {
        // The subrace migration owes the player a base choice — picking
        // is the whole point, even though a race record exists.
        assertTrue(RaceManager.raceChoiceOpen(true, true));
    }
}
