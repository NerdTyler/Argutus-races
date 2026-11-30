package com.argutus.races;

import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The two additive seam reads ArgutusFaith 1.2.12 resolves
 * reflectively against RaceManager (FAITH-SPEC §F14, Races 1.4.15
 * seam completion): hasRace(UUID) for the bestowal pre-check and
 * lineageTurningMillis(UUID) for the founder-stamp backfill ladder,
 * rung 4. Faith's failure mode for a missing seam is silent
 * degradation (the pre-check is skipped and the seam decides; rung 4
 * falls to the rung-5 fallback), so the shape pins replicate Faith's
 * exact reflective lookups — if these pass, Faith resolves. The
 * turning read's sentinel rule is pinned on the pure static the
 * manager consults (the raceChoiceOpen pattern): the recorded
 * instant for a turned record, 0 — never a guessed date — when the
 * record carries none.
 */
class SeamReadsTest {

    // ------------------------------------------------- seam shape
    // Faith's RacesHook resolves, verbatim (RacesHook.resolve):
    //   mc.getMethod("hasRace", UUID.class)
    //   mc.getMethod("lineageTurningMillis", UUID.class)
    // and reads the results as Boolean / Number.

    @Test
    void hasRaceUuidResolvesAsFaithLooksItUp() throws Exception {
        Method m = RaceManager.class.getMethod("hasRace", UUID.class);
        assertEquals(boolean.class, m.getReturnType());
    }

    @Test
    void lineageTurningMillisResolvesAsFaithLooksItUp() throws Exception {
        Method m = RaceManager.class.getMethod("lineageTurningMillis", UUID.class);
        assertEquals(long.class, m.getReturnType());
    }

    @Test
    void shippedPlayerOverloadIsUntouched() throws Exception {
        // hasRace(Player) predates the seam and is NOT renamed away.
        // It delegates to the UUID read (getRace of the player's own
        // uuid), so the two overloads cannot disagree — one read, one
        // answer, for present and absent records alike.
        Method m = RaceManager.class.getMethod("hasRace", Player.class);
        assertEquals(boolean.class, m.getReturnType());
    }

    // --------------------------------------------- the turning read

    @Test
    void turnedRecordReturnsItsRecordedInstant() {
        UUID sire = UUID.randomUUID();
        RaceManager.LineageEntry e = new RaceManager.LineageEntry(sire, 1_700_000_000_000L, false);
        assertEquals(1_700_000_000_000L, RaceManager.lineageTurningMillis(e));
    }

    @Test
    void curedRecordKeepsItsInstant() {
        // Cured is a status in the record, never an erasure: a cured
        // founder's lineage still dates the founding-time turning —
        // exactly the case rung 4 exists to prove.
        UUID sire = UUID.randomUUID();
        RaceManager.LineageEntry e = new RaceManager.LineageEntry(sire, 1_650_000_000_000L, false);
        e.cured = true;
        assertEquals(1_650_000_000_000L, RaceManager.lineageTurningMillis(e));
    }

    @Test
    void absentRecordReadsUnknown() {
        // No lineage entry at all (never turned by a sire, or no
        // record): 0 — Faith's "none datable" — and the ladder falls
        // to rung 5 rather than brand on a guess.
        assertEquals(0L, RaceManager.lineageTurningMillis((RaceManager.LineageEntry) null));
    }

    @Test
    void undatedLegacyEntryReadsUnknown() {
        // A legacy entry whose recorded time is 0 carries no datable
        // instant; the read passes 0 through untouched.
        UUID sire = UUID.randomUUID();
        RaceManager.LineageEntry e = new RaceManager.LineageEntry(sire, 0L, false);
        assertEquals(0L, RaceManager.lineageTurningMillis(e));
    }
}
