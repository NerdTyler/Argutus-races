package com.argutus.races;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Path;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Morph persistence (1.4.17): the per-player morph fields survive the
 * RaceStore round trip (roll stored once, unlock + provenance, first
 * morph, beacon toggle), a morph-only record is NOT "empty" (it must
 * be written, or the roll would re-roll), and the church store keeps
 * trait/founder/beacon across designation and beacon flips — read
 * fresh by a second instance over the same directory (the two-server
 * shape).
 */
class MorphStoreTest {

    @TempDir
    Path dir;

    private RaceStore store() {
        return new RaceStore(dir.toFile(), Logger.getLogger("test"));
    }

    @Test
    void morphFieldsRoundTrip() {
        RaceStore store = store();
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        rec.race = "TREANT";
        rec.subrace = "VAMPIRE";
        rec.morphRolled = true;
        rec.morphUnlocked = true;
        rec.morphSource = "MANIFESTATION";
        rec.morphUsed = true;
        rec.morphBeacons = Boolean.FALSE;
        store.writePlayer(id, rec);

        RaceStore.PlayerRecord back = store.readPlayer(id);
        assertTrue(back.morphRolled);
        assertTrue(back.morphUnlocked);
        assertEquals("MANIFESTATION", back.morphSource);
        assertTrue(back.morphUsed);
        assertEquals(Boolean.FALSE, back.morphBeacons);
    }

    @Test
    void untouchedRecordReadsNoMorphState() {
        RaceStore store = store();
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        rec.race = "ELF";
        store.writePlayer(id, rec);

        RaceStore.PlayerRecord back = store.readPlayer(id);
        assertFalse(back.morphRolled);
        assertFalse(back.morphUnlocked);
        assertNull(back.morphSource);
        assertFalse(back.morphUsed);
        assertNull(back.morphBeacons); // absent = config default, not a stored "off"
    }

    @Test
    void morphOnlyRecordIsNotEmpty() {
        // A character whose ONLY state is the spent roll must still be
        // written to disk — isEmpty drives the no-junk-files rule, and
        // losing the roll would let it re-roll on the other server.
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        rec.morphRolled = true;
        assertFalse(rec.isEmpty());
        rec = new RaceStore.PlayerRecord();
        rec.morphBeacons = Boolean.TRUE;
        assertFalse(rec.isEmpty());
    }

    @Test
    void citizenRecordRoundTripsMorphAndLineage() {
        RaceStore store = store();
        UUID citizen = UUID.randomUUID();
        UUID sire = UUID.randomUUID();
        RaceStore.CitizenRecord rec = new RaceStore.CitizenRecord();
        rec.lineageSire = sire.toString();
        rec.morphRolled = true;
        rec.morphUnlocked = true;
        rec.morphSource = "MANIFESTATION";
        assertFalse(rec.isEmpty(), "a citizen carrying morph state is a real record");
        store.writeCitizen(citizen, rec);

        RaceStore.CitizenRecord back = store.readCitizen(citizen);
        assertEquals(sire.toString(), back.lineageSire, "the retained lineage sire survives");
        assertTrue(back.morphRolled && back.morphUnlocked, "the citizen's one roll and its hit persist");
        assertEquals("MANIFESTATION", back.morphSource);
        assertTrue(new RaceStore.CitizenRecord().isEmpty(), "a blank citizen record stays empty");
    }

    @Test
    void churchStoreRoundTripAndBeaconPreservation() {
        File folder = dir.toFile();
        MorphChurchStore churches = new MorphChurchStore(folder, Logger.getLogger("test"));
        UUID founder = UUID.randomUUID();

        assertNull(churches.traitOf("CULT_OF_THE_BLOOD"));
        assertFalse(churches.beaconOn("CULT_OF_THE_BLOOD"));

        churches.designate("CULT_OF_THE_BLOOD", MorphForm.BAT, founder);
        assertEquals(MorphForm.BAT, churches.traitOf("CULT_OF_THE_BLOOD"));
        assertFalse(churches.beaconOn("CULT_OF_THE_BLOOD"));

        churches.setBeacon("CULT_OF_THE_BLOOD", founder, true);
        assertTrue(churches.beaconOn("CULT_OF_THE_BLOOD"));
        assertEquals(MorphForm.BAT, churches.traitOf("CULT_OF_THE_BLOOD"));

        // Re-designation keeps the lit beacon; a second instance over
        // the same directory (the other server) reads the same facts.
        churches.designate("CULT_OF_THE_BLOOD", MorphForm.BAT, founder);
        MorphChurchStore other = new MorphChurchStore(folder, Logger.getLogger("test"));
        assertTrue(other.beaconOn("CULT_OF_THE_BLOOD"));
        assertEquals(founder, other.entry("CULT_OF_THE_BLOOD").founder());
    }

    @Test
    void churchStoreResolvesIntoTheSharedPlayersDirectory() {
        // 1.4.20: the store lives in players/ — the ONE directory both
        // servers share (vanilla bind-mounts hybrid's ArgutusRaces/
        // players). In the data-folder root it would silently diverge.
        File folder = dir.toFile();
        File resolved = MorphChurchStore.storeFile(folder);
        assertEquals(new File(new File(folder, "players"), "morph-churches.yml"), resolved);
        assertEquals("players", resolved.getParentFile().getName());

        // And a write lands at the shared path — never at the root.
        MorphChurchStore churches = new MorphChurchStore(folder, Logger.getLogger("test"));
        churches.designate("CULT_OF_THE_BLOOD", MorphForm.BAT, UUID.randomUUID());
        assertTrue(resolved.isFile());
        assertFalse(new File(folder, "morph-churches.yml").exists());
    }

    @Test
    void beaconCanExistBeforeAnyTrait() {
        // A beacon marks the church itself — finding churches is meant
        // to be easy, trait or no trait.
        MorphChurchStore churches = new MorphChurchStore(dir.toFile(), Logger.getLogger("test"));
        UUID founder = UUID.randomUUID();
        churches.setBeacon("SHRINE_OF_THE_SEA", founder, true);
        assertTrue(churches.beaconOn("SHRINE_OF_THE_SEA"));
        assertNull(churches.traitOf("SHRINE_OF_THE_SEA"));
    }

    @Test
    void perFormRecordRoundTrips() {
        RaceStore store = store();
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        rec.race = "TREANT";
        rec.subrace = "VAMPIRE";
        rec.morphForms.put("BAT", "GRANT");
        rec.morphForms.put("BEE", "MANIFESTATION");
        rec.morphForms.put("DOLPHIN", "FEAT");
        rec.morphBatRolled = true;
        rec.morphRolled = true;
        rec.morphLastForm = "BEE";
        rec.morphTeachReadyAt = 123456789L;
        rec.morphPetitionAt = 555L;
        rec.morphDebtUntil = 999999L;
        rec.morphFeats.put("long-swim", 2500L);
        assertFalse(rec.isEmpty());
        store.writePlayer(id, rec);

        RaceStore.PlayerRecord back = store.readPlayer(id);
        assertEquals(3, back.morphForms.size(), "every earned form persists with its channel");
        assertEquals("GRANT", back.morphForms.get("BAT"));
        assertEquals("FEAT", back.morphForms.get("DOLPHIN"));
        assertTrue(back.morphBatRolled && back.morphRolled, "both one-roll-ever flags persist independently");
        assertEquals("BEE", back.morphLastForm);
        assertEquals(123456789L, back.morphTeachReadyAt);
        assertEquals(555L, back.morphPetitionAt);
        assertEquals(999999L, back.morphDebtUntil);
        assertEquals(2500L, back.morphFeats.get("long-swim"));
    }

    @Test
    void recordWithoutAStowWritesNoStowSectionAndReadsClean() {
        // 1.4.21: the armor stow is opt-in state — a record that never
        // stowed writes no morph-stowed-armor section at all, and a
        // fresh read reports an empty stow (so the join/respawn
        // restore stays a no-op for the never-morphed). The stow's
        // decision table itself is ArmorStowLogicTest's; the pieces
        // are ItemStacks, which the registry-era APIs cannot build
        // off a live server, so the store-level test pins the shape.
        RaceStore store = store();
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        rec.race = "TREANT";
        assertFalse(rec.hasStowedArmor());
        assertFalse(rec.isEmpty());
        store.writePlayer(id, rec);

        String text;
        try {
            text = java.nio.file.Files.readString(store.playerFile(id).toPath());
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        assertFalse(text.contains("morph-stowed-armor"), "no stow, no section");

        RaceStore.PlayerRecord back = store.readPlayer(id);
        assertFalse(back.hasStowedArmor());
        assertTrue(back.morphStowedArmor == null
                || back.morphStowedArmor.stream().allMatch(java.util.Objects::isNull));
    }

    @Test
    void legacySingleUnlockMigratesToTheNativeForm() {
        RaceStore store = store();
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        rec.race = "TREANT";
        rec.subrace = "VAMPIRE";
        rec.morphUnlocked = true;
        rec.morphSource = "MANIFESTATION";
        store.writePlayer(id, rec);

        RaceStore.PlayerRecord back = store.readPlayer(id);
        // Vampire precedence: the legacy unlock was the bat.
        assertEquals("MANIFESTATION", back.morphForms.get("BAT"),
                "a legacy unlock migrates to the character's native (precedence) form");
    }
}
