package com.argutus.races;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SubraceLogicTest {

    // ------------------------------------------------------- subrace unity

    @Test
    void effectiveRaceIsSubraceWhenVampire() {
        assertEquals("VAMPIRE", SubraceLogic.effectiveRaceId("DWARF", "VAMPIRE"));
        assertEquals("VAMPIRE", SubraceLogic.effectiveRaceId("TREANT", "vampire"));
        assertEquals("VAMPIRE", SubraceLogic.effectiveRaceId(null, "VAMPIRE"));
    }

    @Test
    void effectiveRaceIsBaseRaceOtherwise() {
        assertEquals("DWARF", SubraceLogic.effectiveRaceId("DWARF", null));
        assertEquals("DWARF", SubraceLogic.effectiveRaceId("DWARF", ""));
        assertEquals("ELF", SubraceLogic.effectiveRaceId("elf", null));
        assertNull(SubraceLogic.effectiveRaceId(null, null));
    }

    /** The ethnostate acceptance matrix from the spec, at the function level. */
    @Test
    void ethnostateAcceptanceMatrix() {
        // A vampire of any base race is "VAMPIRE" to an ethnostate check...
        assertEquals("VAMPIRE", SubraceLogic.effectiveRaceId("DWARF", "VAMPIRE"));
        // ...and a non-vampire Dwarf stays DWARF even if his cousin turned.
        assertEquals("DWARF", SubraceLogic.effectiveRaceId("DWARF", null));
    }

    // ----------------------------------------------------- bespoke variants

    @Test
    void bespokeVariantsAreTheTwoDesignedPairs() {
        assertEquals("CURSED_TREANT", SubraceLogic.bespokeVariant("TREANT", "VAMPIRE"));
        assertEquals("BLOOD_DEMON", SubraceLogic.bespokeVariant("DEMON", "VAMPIRE"));
        assertEquals("Cursed Treant", SubraceLogic.variantDisplayName("CURSED_TREANT"));
        assertEquals("Blood Demon", SubraceLogic.variantDisplayName("BLOOD_DEMON"));
    }

    @Test
    void otherPairsAreStandardOverlays() {
        for (String base : new String[]{"HUMAN", "ELF", "DWARF", "ORC", "HALFLING",
                "TIEFLING", "MERFOLK", "AARAKOCRA"}) {
            assertNull(SubraceLogic.bespokeVariant(base, "VAMPIRE"), base);
        }
        assertNull(SubraceLogic.bespokeVariant("TREANT", null));
        assertNull(SubraceLogic.bespokeVariant("DEMON", null));
    }

    // ------------------------------------------------------ signature slot

    @Test
    void signatureSlotResolutionAndCureRestore() {
        // Carrying the subrace: its active holds the slot.
        assertEquals("Summon Thrall",
                SubraceLogic.signatureSpellName("Stoneform", "VAMPIRE", "Summon Thrall"));
        assertEquals("Summon Thrall",
                SubraceLogic.signatureSpellName("Flame Leap", "VAMPIRE", "Summon Thrall"));
        // Cured (no subrace): the base race's active is restored.
        assertEquals("Stoneform", SubraceLogic.signatureSpellName("Stoneform", null, "Summon Thrall"));
        assertEquals("Bloom", SubraceLogic.signatureSpellName("Bloom", "", null));
    }

    @Test
    void displayNames() {
        assertEquals("Cursed Treant", SubraceLogic.displayName("Treant", "Vampire", "CURSED_TREANT"));
        assertEquals("Blood Demon", SubraceLogic.displayName("Demon", "Vampire", "BLOOD_DEMON"));
        assertEquals("Dwarf-Vampire", SubraceLogic.displayName("Dwarf", "Vampire", null));
        assertEquals("Dwarf", SubraceLogic.displayName("Dwarf", null, null));
    }

    // ------------------------------------------------------------ turning

    @Test
    void turningPeriodMath() {
        long accept = 1_000_000L;
        long period = 20 * 60_000L; // one night cycle at the default 20 minutes
        assertEquals(accept + period, SubraceLogic.turningCompletesAt(accept, period));
        assertFalse(SubraceLogic.turningComplete(accept + period - 1, accept + period));
        assertTrue(SubraceLogic.turningComplete(accept + period, accept + period));
    }

    @Test
    void sirePaysFromTheHungerBar() {
        assertTrue(SubraceLogic.sireCanPay(10, 4));
        assertFalse(SubraceLogic.sireCanPay(4, 4)); // must keep something in the bar
        assertFalse(SubraceLogic.sireCanPay(2, 4));
        assertEquals(6, SubraceLogic.foodAfterTurningCost(10, 4));
        assertEquals(0, SubraceLogic.foodAfterTurningCost(3, 4));
    }

    // ---------------------------------------------------------- blood-ward

    @Test
    void wardStateMachine() {
        long now = 5_000_000L;
        long expiry = SubraceLogic.wardExpiry(now, 5);
        assertEquals(now + 300_000L, expiry);
        assertTrue(SubraceLogic.wardActive(now, expiry));
        assertTrue(SubraceLogic.wardActive(expiry - 1, expiry));
        assertFalse(SubraceLogic.wardActive(expiry, expiry));
        assertFalse(SubraceLogic.wardActive(now, 0L)); // never granted
        // Warning window: last 30 seconds.
        assertFalse(SubraceLogic.wardWarnDue(now, expiry, 30_000L));
        assertTrue(SubraceLogic.wardWarnDue(expiry - 20_000L, expiry, 30_000L));
        assertFalse(SubraceLogic.wardWarnDue(expiry + 1, expiry, 30_000L));
    }

    // ----------------------------------------------------- citizen turning

    @Test
    void citizenDisposition() {
        // Dark-faith citizens and the morbid/curious accept readily.
        assertEquals(SubraceLogic.Disposition.ACCEPT,
                SubraceLogic.citizenDisposition(true, "NONE", 0.99, 0.4, 0.7));
        assertEquals(SubraceLogic.Disposition.ACCEPT,
                SubraceLogic.citizenDisposition(false, "MORBID", 0.99, 0.4, 0.7));
        assertEquals(SubraceLogic.Disposition.ACCEPT,
                SubraceLogic.citizenDisposition(false, "curious", 0.99, 0.4, 0.7));
        // Everyone else answers by roll.
        assertEquals(SubraceLogic.Disposition.REFUSE,
                SubraceLogic.citizenDisposition(false, "LOYAL", 0.10, 0.4, 0.7));
        assertEquals(SubraceLogic.Disposition.FLEE,
                SubraceLogic.citizenDisposition(false, "LOYAL", 0.50, 0.4, 0.7));
        assertEquals(SubraceLogic.Disposition.REPORT,
                SubraceLogic.citizenDisposition(false, "LOYAL", 0.90, 0.4, 0.7));
    }

    // ------------------------------------------------------------ migration

    @Test
    void migrationDecisions() {
        assertEquals(SubraceLogic.MigrationAction.TYLER_CURSED_TREANT,
                SubraceLogic.migrationFor("4494dd07-9a8b-491d-a73e-6e85f304a2a6", "VAMPIRE"));
        assertEquals(SubraceLogic.MigrationAction.PROMPT_BASE_CHOICE,
                SubraceLogic.migrationFor("c41c966d-3117-43b2-958a-65ab285589c2", "VAMPIRE"));
        assertEquals(SubraceLogic.MigrationAction.NONE,
                SubraceLogic.migrationFor("4494dd07-9a8b-491d-a73e-6e85f304a2a6", "DWARF"));
        assertEquals(SubraceLogic.MigrationAction.NONE,
                SubraceLogic.migrationFor("c41c966d-3117-43b2-958a-65ab285589c2", "HALFLING"));
    }

    // ------------------------------------------- the no-passive-spread law

    /**
     * THE INVARIANT: the grant-source enum is the complete list of doors.
     * If a future change adds a passive/aura/contact spread value, this
     * test fails — vampirism moves only by selection, deliberate turning,
     * the mod hook, an admin, or migration. Never by weather.
     */
    @Test
    void noPassiveSpreadGrantPathExists() {
        var values = SubraceLogic.GrantSource.values();
        assertEquals(5, values.length);
        for (var v : values) {
            String n = v.name();
            assertFalse(n.contains("PASSIVE") || n.contains("AURA") || n.contains("CONTACT")
                    || n.contains("AMBIENT") || n.contains("RANDOM"), n);
        }
        assertNotNull(SubraceLogic.GrantSource.valueOf("SELECTION"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("TURNING"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("MOD_HOOK"));
    }
}
