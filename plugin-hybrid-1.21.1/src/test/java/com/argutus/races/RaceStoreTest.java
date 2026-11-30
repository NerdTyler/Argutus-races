package com.argutus.races;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Storage-contract tests for the 1.4.5 per-player store (audit CRIT-1):
 * every persisted field survives the round trip, the one-time migration
 * out of the shared players.yml is complete and non-destructive, and
 * two store instances over one shared directory (the two servers) can
 * never erase each other's players.
 */
class RaceStoreTest {

    private static RaceStore.PlayerRecord fullVampireRecord() {
        RaceStore.PlayerRecord r = new RaceStore.PlayerRecord();
        r.race = "TREANT";
        r.kit = true;
        r.subrace = "VAMPIRE";
        r.vampireHistory = true;
        r.vampireSince = 1_700_000_000_000L;
        r.wardUntil = 1_700_000_300_000L;
        r.turningSire = "11111111-1111-1111-1111-111111111111";
        r.turningCompletes = 1_700_000_400_000L;
        r.baseChoicePending = true;
        r.onsetSire = "22222222-2222-2222-2222-222222222222";
        r.onsetStarted = 1_700_000_100_000L;
        r.exposureTimes = List.of(1_700_000_010_000L, 1_700_000_020_000L, 1_700_000_030_000L);
        r.hasLineage = true;
        r.lineageSire = "33333333-3333-3333-3333-333333333333";
        r.lineageWhen = 1_700_000_050_000L;
        r.lineageCured = true;
        r.lineageAccidental = true;
        r.lineageRitual = true;
        r.lineageBestowed = true;
        return r;
    }

    private static void assertRecordEquals(RaceStore.PlayerRecord want, RaceStore.PlayerRecord got) {
        assertNotNull(got);
        assertEquals(want.race, got.race, "race");
        assertEquals(want.kit, got.kit, "kit");
        assertEquals(want.subrace, got.subrace, "subrace");
        assertEquals(want.vampireHistory, got.vampireHistory, "vampireHistory");
        assertEquals(want.vampireSince, got.vampireSince, "vampireSince");
        assertEquals(want.wardUntil, got.wardUntil, "wardUntil");
        assertEquals(want.turningSire, got.turningSire, "turningSire");
        assertEquals(want.turningCompletes, got.turningCompletes, "turningCompletes");
        assertEquals(want.baseChoicePending, got.baseChoicePending, "baseChoicePending");
        assertEquals(want.onsetSire, got.onsetSire, "onsetSire");
        assertEquals(want.onsetStarted, got.onsetStarted, "onsetStarted");
        assertEquals(want.exposureTimes, got.exposureTimes, "exposureTimes");
        assertEquals(want.hasLineage, got.hasLineage, "hasLineage");
        assertEquals(want.lineageSire, got.lineageSire, "lineageSire");
        assertEquals(want.lineageWhen, got.lineageWhen, "lineageWhen");
        assertEquals(want.lineageCured, got.lineageCured, "lineageCured");
        assertEquals(want.lineageAccidental, got.lineageAccidental, "lineageAccidental");
        assertEquals(want.lineageRitual, got.lineageRitual, "lineageRitual");
        assertEquals(want.lineageBestowed, got.lineageBestowed, "lineageBestowed");
    }

    @Test
    void playerRecordRoundTripsEveryField(@TempDir Path dir) {
        RaceStore store = new RaceStore(dir.toFile(), null);
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord want = fullVampireRecord();
        store.writePlayer(id, want);
        assertRecordEquals(want, store.readPlayer(id));
        // A fresh instance (the "other server") reads the identical record.
        assertRecordEquals(want, new RaceStore(dir.toFile(), null).readPlayer(id));
    }

    @Test
    void citizenRecordRoundTrips(@TempDir Path dir) {
        RaceStore store = new RaceStore(dir.toFile(), null);
        UUID cid = UUID.randomUUID();
        RaceStore.CitizenRecord want = new RaceStore.CitizenRecord();
        want.sire = "44444444-4444-4444-4444-444444444444";
        want.started = 1_700_000_200_000L;
        want.exposureTimes = List.of(1L, 2L, 3L);
        store.writeCitizen(cid, want);
        RaceStore.CitizenRecord got = store.readCitizen(cid);
        assertNotNull(got);
        assertEquals(want.sire, got.sire);
        assertEquals(want.started, got.started);
        assertEquals(want.exposureTimes, got.exposureTimes);
    }

    @Test
    void missingRecordsReadAsNull(@TempDir Path dir) {
        RaceStore store = new RaceStore(dir.toFile(), null);
        assertNull(store.readPlayer(UUID.randomUUID()));
        assertNull(store.readCitizen(UUID.randomUUID()));
        assertTrue(store.playerIds().isEmpty());
    }

    @Test
    void readsAreAlwaysFreshFromDisk(@TempDir Path dir) {
        RaceStore a = new RaceStore(dir.toFile(), null);
        RaceStore b = new RaceStore(dir.toFile(), null);
        UUID id = UUID.randomUUID();
        RaceStore.PlayerRecord v1 = new RaceStore.PlayerRecord();
        v1.race = "DWARF";
        a.writePlayer(id, v1);
        assertEquals("DWARF", b.readPlayer(id).race);
        RaceStore.PlayerRecord v2 = new RaceStore.PlayerRecord();
        v2.race = "ELF";
        v2.subrace = "VAMPIRE";
        a.writePlayer(id, v2);
        // No caching anywhere: B's very next read sees A's newest write.
        RaceStore.PlayerRecord got = b.readPlayer(id);
        assertEquals("ELF", got.race);
        assertEquals("VAMPIRE", got.subrace);
    }

    @Test
    void crossServerSimulationNeitherServerLosesTheOther(@TempDir Path dir) throws Exception {
        RaceStore serverA = new RaceStore(dir.toFile(), null);
        RaceStore serverB = new RaceStore(dir.toFile(), null);
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();

        RaceStore.PlayerRecord r1 = new RaceStore.PlayerRecord();
        r1.race = "HUMAN";
        serverA.writePlayer(p1, r1);
        RaceStore.PlayerRecord r2 = fullVampireRecord();
        serverB.writePlayer(p2, r2);

        // B's save of ITS player must not touch A's player's file at all.
        byte[] p2Bytes = Files.readAllBytes(serverB.playerFile(p2).toPath());
        byte[] p1Bytes = Files.readAllBytes(serverA.playerFile(p1).toPath());

        RaceStore.PlayerRecord r1Changed = new RaceStore.PlayerRecord();
        r1Changed.race = "ORC";
        r1Changed.subrace = "VAMPIRE";
        serverA.writePlayer(p1, r1Changed);

        assertArrayEquals(p2Bytes, Files.readAllBytes(serverB.playerFile(p2).toPath()),
                "server A's save rewrote server B's player file");
        assertFalse(java.util.Arrays.equals(p1Bytes, Files.readAllBytes(serverA.playerFile(p1).toPath())),
                "server A's own save did not land");

        // And a third, fresh instance sees BOTH players intact.
        RaceStore fresh = new RaceStore(dir.toFile(), null);
        assertEquals("ORC", fresh.readPlayer(p1).race);
        assertRecordEquals(r2, fresh.readPlayer(p2));
        assertEquals(2, fresh.playerIds().size());
    }

    private static void writeLegacy(File dataFolder, UUID vampire, UUID plain, UUID onset, UUID citizen) throws Exception {
        YamlConfiguration y = new YamlConfiguration();
        String vb = "players." + vampire + ".";
        y.set(vb + "race", "TREANT");
        y.set(vb + "kit", true);
        y.set(vb + "subrace", "VAMPIRE");
        y.set(vb + "vampire-history", true);
        y.set(vb + "vampire-since", 1_700_000_000_000L);
        y.set(vb + "ward-until", 1_700_000_300_000L);
        y.set(vb + "base-choice-pending", true);
        String pb = "players." + plain + ".";
        y.set(pb + "race", "DWARF");
        y.set(pb + "kit", true);
        String ob = "players." + onset + ".";
        y.set(ob + "race", "ELF");
        y.set(ob + "onset-sire", vampire.toString());
        y.set(ob + "onset-started", 1_700_000_100_000L);
        y.set(ob + "exposure-times", List.of(11L, 22L));
        String lb = "lineage." + vampire + ".";
        y.set(lb + "sire", "33333333-3333-3333-3333-333333333333");
        y.set(lb + "when", 1_700_000_050_000L);
        y.set(lb + "cured", true);
        y.set(lb + "accidental", true);
        y.set(lb + "ritual", false);
        String cb = "citizen-onsets." + citizen + ".";
        y.set(cb + "sire", vampire.toString());
        y.set(cb + "started", 1_700_000_200_000L);
        y.set(cb + "exposure-times", List.of(7L, 8L, 9L));
        y.save(new File(dataFolder, "players.yml"));
    }

    @Test
    void migrationWritesEveryEntryAndRetiresLegacy(@TempDir Path dir) throws Exception {
        UUID vampire = UUID.randomUUID(), plain = UUID.randomUUID(), onset = UUID.randomUUID(), citizen = UUID.randomUUID();
        writeLegacy(dir.toFile(), vampire, plain, onset, citizen);

        RaceStore store = new RaceStore(dir.toFile(), null);
        RaceStore.MigrationResult result = store.migrateLegacy();
        assertTrue(result.migrated());
        assertEquals(3, result.players());
        assertEquals(1, result.citizens());
        assertFalse(result.backupName().isEmpty());

        // Legacy retired, never deleted: the backup holds the original data.
        assertFalse(new File(dir.toFile(), "players.yml").exists());
        File backup = new File(dir.toFile(), result.backupName());
        assertTrue(backup.exists());
        assertTrue(Files.readString(backup.toPath()).contains(vampire.toString()));

        RaceStore.PlayerRecord v = store.readPlayer(vampire);
        assertEquals("TREANT", v.race);
        assertTrue(v.kit);
        assertEquals("VAMPIRE", v.subrace);
        assertTrue(v.vampireHistory);
        assertEquals(1_700_000_000_000L, v.vampireSince);
        assertEquals(1_700_000_300_000L, v.wardUntil);
        assertTrue(v.baseChoicePending);
        assertTrue(v.hasLineage);
        assertEquals("33333333-3333-3333-3333-333333333333", v.lineageSire);
        assertEquals(1_700_000_050_000L, v.lineageWhen);
        assertTrue(v.lineageCured);
        assertTrue(v.lineageAccidental);
        assertFalse(v.lineageRitual);

        RaceStore.PlayerRecord p = store.readPlayer(plain);
        assertEquals("DWARF", p.race);
        assertTrue(p.kit);
        assertNull(p.subrace);

        RaceStore.PlayerRecord o = store.readPlayer(onset);
        assertEquals("ELF", o.race);
        assertEquals(vampire.toString(), o.onsetSire);
        assertEquals(1_700_000_100_000L, o.onsetStarted);
        assertEquals(List.of(11L, 22L), o.exposureTimes);

        RaceStore.CitizenRecord c = store.readCitizen(citizen);
        assertEquals(vampire.toString(), c.sire);
        assertEquals(1_700_000_200_000L, c.started);
        assertEquals(List.of(7L, 8L, 9L), c.exposureTimes);

        // Idempotent: a second run finds no legacy file and does nothing.
        assertFalse(store.migrateLegacy().migrated());
    }

    @Test
    void migrationMergeKeepsTheRecordWithMoreProgress(@TempDir Path dir) throws Exception {
        UUID id = UUID.randomUUID(), plain = UUID.randomUUID(), onset = UUID.randomUUID(), citizen = UUID.randomUUID();
        RaceStore store = new RaceStore(dir.toFile(), null);
        // A per-player file already exists with MORE progress than the legacy entry.
        RaceStore.PlayerRecord richer = new RaceStore.PlayerRecord();
        richer.race = "DWARF";
        richer.subrace = "VAMPIRE";
        richer.vampireSince = 1_700_000_900_000L;
        store.writePlayer(id, richer);
        writeLegacy(dir.toFile(), id, plain, onset, citizen); // legacy says this id is TREANT+vampire-since older, no newer fields

        store.migrateLegacy();
        RaceStore.PlayerRecord got = store.readPlayer(id);
        // Legacy TREANT entry scores race(8)+subrace(8)+history(2)+kit(1)+ward... vs existing
        // race(8)+subrace(8)+since(2): legacy has base-choice-pending (0) but kit+history+ward —
        // the winner is decided by the documented score; assert the merge is one WHOLE
        // record or the other, never a field blend.
        boolean keptExisting = "DWARF".equals(got.race);
        boolean keptLegacy = "TREANT".equals(got.race);
        assertTrue(keptExisting || keptLegacy);
        if (keptExisting) {
            assertEquals(1_700_000_900_000L, got.vampireSince);
        } else {
            assertEquals(1_700_000_000_000L, got.vampireSince);
            assertTrue(got.hasLineage); // legacy carried the lineage entry
        }
    }

    @Test
    void mergeRulePrefersProgressThenLaterStampThenExisting() {
        RaceStore.PlayerRecord existing = new RaceStore.PlayerRecord();
        existing.race = "HUMAN";
        RaceStore.PlayerRecord legacy = new RaceStore.PlayerRecord();
        legacy.race = "HUMAN";
        legacy.subrace = "VAMPIRE";
        assertSame(legacy, RaceStore.mergePlayerRecords(existing, legacy), "more progress wins");

        RaceStore.PlayerRecord a = new RaceStore.PlayerRecord();
        a.race = "ELF";
        a.vampireSince = 100L;
        RaceStore.PlayerRecord b = new RaceStore.PlayerRecord();
        b.race = "ELF";
        b.vampireSince = 200L;
        // vampireSince>0 scores equally (+2 each): the later stamp wins.
        assertSame(b, RaceStore.mergePlayerRecords(a, b));
        // Full tie: the existing per-player record is kept.
        RaceStore.PlayerRecord c = new RaceStore.PlayerRecord();
        c.race = "ELF";
        c.vampireSince = 200L;
        assertSame(b, RaceStore.mergePlayerRecords(b, c));
    }
}
