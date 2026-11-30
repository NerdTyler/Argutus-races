package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The Vampire Church bestowal seam (FAITH-SPEC §F14, Races 1.4.15):
 * the pure refusal decision behind RaceManager.bestowVampire, the
 * bestowed lineage marker the ONE grant door writes for a BESTOWAL
 * grant, and the pin that the new source leaves cure/restore law
 * untouched. The grant door itself needs a live server (it fires the
 * Bukkit event bus), exactly like every other grant source — what
 * pins headless is the decision, the marker selection, and the entry
 * the door constructs.
 */
class BestowalTest {

    // ------------------------------------------------ seam decision table

    @Test
    void allClearGrants() {
        assertEquals(SubraceLogic.BestowalDecision.GRANT,
                SubraceLogic.bestowalDecision(false, true, false, false, true));
    }

    @Test
    void alreadyVampireRefuses() {
        assertEquals(SubraceLogic.BestowalDecision.ALREADY_VAMPIRE,
                SubraceLogic.bestowalDecision(true, true, false, false, true));
    }

    @Test
    void noBaseRaceRefuses() {
        assertEquals(SubraceLogic.BestowalDecision.NO_BASE_RACE,
                SubraceLogic.bestowalDecision(false, false, false, false, true));
    }

    @Test
    void pendingTurningRefuses() {
        assertEquals(SubraceLogic.BestowalDecision.TURNING_IN_PROGRESS,
                SubraceLogic.bestowalDecision(false, true, true, false, true));
    }

    @Test
    void blessedRefuses() {
        // The seam's blessed input is Races' own FaithHook read, fail-closed
        // (1.4.6): hook uncertainty arrives here as blocked, and blocked
        // refuses — the blessing bars the sickness taking root.
        assertEquals(SubraceLogic.BestowalDecision.BLESSED,
                SubraceLogic.bestowalDecision(false, true, false, true, true));
    }

    @Test
    void sireWhoCannotPayRefuses() {
        assertEquals(SubraceLogic.BestowalDecision.SIRE_CANNOT_PAY,
                SubraceLogic.bestowalDecision(false, true, false, false, false));
    }

    @Test
    void refusalOrderIsTheBriefsOrder() {
        // alreadyVampire outranks all; hasRace next; then pendingTurning,
        // blessed, and only lastly the sire's purse.
        assertEquals(SubraceLogic.BestowalDecision.ALREADY_VAMPIRE,
                SubraceLogic.bestowalDecision(true, false, true, true, false));
        assertEquals(SubraceLogic.BestowalDecision.NO_BASE_RACE,
                SubraceLogic.bestowalDecision(false, false, true, true, false));
        assertEquals(SubraceLogic.BestowalDecision.TURNING_IN_PROGRESS,
                SubraceLogic.bestowalDecision(false, true, true, true, false));
        assertEquals(SubraceLogic.BestowalDecision.BLESSED,
                SubraceLogic.bestowalDecision(false, true, false, true, false));
    }

    // ------------------------------------------------------- the door list

    @Test
    void bestowalIsADoor() {
        assertNotNull(SubraceLogic.GrantSource.valueOf("BESTOWAL"));
    }

    // --------------------------------------------------- lineage marker

    @Test
    void bestowedMarkerSelection() {
        // Only a BESTOWAL grant writes the bestowed marker — the same
        // one-source-one-marker discipline as RITUAL and ACCIDENTAL.
        assertTrue(SubraceLogic.bestowedLineage(SubraceLogic.GrantSource.BESTOWAL));
        for (SubraceLogic.GrantSource s : SubraceLogic.GrantSource.values()) {
            if (s != SubraceLogic.GrantSource.BESTOWAL) {
                assertFalse(SubraceLogic.bestowedLineage(s), s.name());
            }
        }
    }

    @Test
    void bestowalLineageEntryRecordsSireAndMarker() {
        // The entry the grant door constructs for a BESTOWAL grant (sire =
        // the officiant, marker set — the construction mirrors
        // grantSubrace's bestowedLineage(source) call): a normal deliberate
        // entry in every other field, and NOT a self-sire link, so the
        // progeny count includes the bestowed (progenyCount excludes only
        // self-sire entries).
        UUID sire = UUID.randomUUID();
        UUID recipient = UUID.randomUUID();
        RaceManager.LineageEntry e = new RaceManager.LineageEntry(sire, 1_700_000_000_000L,
                false, SubraceLogic.accidentalLineage(SubraceLogic.GrantSource.BESTOWAL),
                SubraceLogic.ritualLineage(SubraceLogic.GrantSource.BESTOWAL),
                SubraceLogic.bestowedLineage(SubraceLogic.GrantSource.BESTOWAL));
        assertEquals(sire, e.sire);
        assertFalse(sire.equals(recipient));
        assertTrue(e.bestowed);
        assertFalse(e.accidental);
        assertFalse(e.ritual);
        assertFalse(e.cured);
    }

    // -------------------------------------- cure/restore untouched (§F14)

    @Test
    void bestowalLeavesCureAndRestoreLawUntouched() {
        // BESTOWAL is not a cure or restore door: it writes neither the
        // ritual nor the accidental marker, and the relapse restore
        // decision is exactly as shipped — history restores, no history
        // refuses, already-vampire is an idempotent no-op.
        assertFalse(SubraceLogic.ritualLineage(SubraceLogic.GrantSource.BESTOWAL));
        assertFalse(SubraceLogic.accidentalLineage(SubraceLogic.GrantSource.BESTOWAL));
        assertEquals(SubraceLogic.RestoreDecision.ALREADY_VAMPIRE,
                SubraceLogic.restoreDecision(true, true));
        assertEquals(SubraceLogic.RestoreDecision.RESTORE,
                SubraceLogic.restoreDecision(false, true));
        assertEquals(SubraceLogic.RestoreDecision.NO_HISTORY,
                SubraceLogic.restoreDecision(false, false));
    }
}
