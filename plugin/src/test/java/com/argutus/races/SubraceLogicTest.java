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


    // --------------------------------- bespoke variant headline mechanics

    @Test
    void cursedTreantMoonlightFeedingTicks() {
        // The zone gate: overworld + night + open sky (sky light 15) only.
        assertTrue(SubraceLogic.moonlightFeeds(true, true, 15));
        assertFalse(SubraceLogic.moonlightFeeds(true, true, 14));  // roofed / covered
        assertFalse(SubraceLogic.moonlightFeeds(true, false, 15)); // day feeds nothing
        assertFalse(SubraceLogic.moonlightFeeds(false, true, 15)); // Nether is not moonlight
        // The tick math, mirrored from the treant parent: engine tick = 2s,
        // rate = 8s per food point -> due exactly on the 4th tick.
        int per = 8;
        int accumulated = 0;
        for (int tick = 1; tick <= 3; tick++) {
            accumulated += 2;
            assertFalse(SubraceLogic.feedingTickDue(accumulated, per), "tick " + tick);
        }
        accumulated += 2;
        assertTrue(SubraceLogic.feedingTickDue(accumulated, per));
    }

    @Test
    void sunExposureIsGeometryNotLight() {
        // Open day sky: the ground block sits one below the feet — exposed.
        assertTrue(SubraceLogic.sunExposed(true, true, 74, 75));
        // Standing on the column's highest block (a roof, a treetop): exposed.
        assertTrue(SubraceLogic.sunExposed(true, true, 75, 75));
        // Anything above the feet is cover, however high or thin.
        assertFalse(SubraceLogic.sunExposed(true, true, 76, 75));
        assertFalse(SubraceLogic.sunExposed(true, true, 120, 75));
        // Night and the other dimensions never burn.
        assertFalse(SubraceLogic.sunExposed(true, false, 74, 75));
        assertFalse(SubraceLogic.sunExposed(false, true, 74, 75));
    }

    @Test
    void graveBloomFeedsFungiAndNetherWartNeverLivingCrops() {
        // The curse's garden: fungi / mushrooms / nether wart thrive.
        assertTrue(SubraceLogic.graveBloomThrives("NETHER_WART"));
        assertTrue(SubraceLogic.graveBloomThrives("BROWN_MUSHROOM"));
        assertTrue(SubraceLogic.graveBloomThrives("RED_MUSHROOM"));
        assertTrue(SubraceLogic.graveBloomThrives("CRIMSON_FUNGUS"));
        assertTrue(SubraceLogic.graveBloomThrives("WARPED_FUNGUS"));
        // Only nether wart is ageable and advances.
        assertTrue(SubraceLogic.graveBloomAdvances("NETHER_WART"));
        assertFalse(SubraceLogic.graveBloomAdvances("CRIMSON_FUNGUS"));
        // LIVING crops get NO bonus — the sheet's hard rule.
        for (String crop : new String[]{"WHEAT", "CARROTS", "POTATOES", "BEETROOTS",
                "MELON_STEM", "PUMPKIN_STEM", "SWEET_BERRY_BUSH", "COCOA"}) {
            assertFalse(SubraceLogic.graveBloomThrives(crop), crop);
            assertFalse(SubraceLogic.graveBloomAdvances(crop), crop);
        }
        assertFalse(SubraceLogic.graveBloomThrives(null));
    }

    @Test
    void bloodDemonWardRefreshesOnEveryDrink() {
        // Each successful drink grants a FRESH ward window from the drink,
        // not an extension of the old one (sheet: "grants or refreshes").
        long first = SubraceLogic.wardExpiry(1_000_000L, 5);
        long secondDrink = first - 60_000L; // drank again a minute early
        long refreshed = SubraceLogic.wardExpiry(secondDrink, 5);
        assertEquals(secondDrink + 300_000L, refreshed);
        assertTrue(refreshed > first);
        assertTrue(SubraceLogic.wardActive(secondDrink, refreshed));
        assertFalse(SubraceLogic.wardActive(refreshed, refreshed)); // expiry is exact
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
        // 9 doors: the original five + ACCIDENTAL_FEEDING (Door 3) +
        // RELAPSE (1.4.1, \u00a7F13.7 stage 4 \u2014 a restore of a lifted subrace,
        // fired by Faith's clock through the grant door, NOT passive spread) +
        // RITUAL (Door 4, 1.4.4 \u2014 a deliberate SELF-turning by rite, an act
        // of the seeker's own will, NOT passive spread) +
        // BESTOWAL (1.4.15, FAITH-SPEC \u00a7F14 \u2014 a deliberate turning
        // officiated at a vampire church's temple rite, the officiant
        // standing as sire, NOT passive spread).
        assertEquals(9, values.length);
        for (var v : values) {
            String n = v.name();
            assertFalse(n.contains("PASSIVE") || n.contains("AURA") || n.contains("CONTACT")
                    || n.contains("AMBIENT") || n.contains("RANDOM"), n);
        }
        assertNotNull(SubraceLogic.GrantSource.valueOf("SELECTION"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("TURNING"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("MOD_HOOK"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("RELAPSE"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("RITUAL"));
        assertNotNull(SubraceLogic.GrantSource.valueOf("BESTOWAL"));
    }

    // ------------------------------------------------ door 4: the rite

    @Test
    void ritualEligibilityMatrix() {
        // The one clear path: mortal, unblessed, night, offerings in hand.
        assertEquals(SubraceLogic.RitualEligibility.ELIGIBLE,
                SubraceLogic.ritualEligibility(false, false, true, true));
        // Already turned: nothing to seek (checked first, blocks repeats).
        assertEquals(SubraceLogic.RitualEligibility.ALREADY_VAMPIRE,
                SubraceLogic.ritualEligibility(true, false, true, true));
        assertEquals(SubraceLogic.RitualEligibility.ALREADY_VAMPIRE,
                SubraceLogic.ritualEligibility(true, true, false, false));
        // The blessing bars the rite exactly as it bars Door 3.
        assertEquals(SubraceLogic.RitualEligibility.BLESSED,
                SubraceLogic.ritualEligibility(false, true, true, true));
        // Daylight bars it even with everything else in hand.
        assertEquals(SubraceLogic.RitualEligibility.NOT_NIGHT,
                SubraceLogic.ritualEligibility(false, false, false, true));
        // Missing offerings bar it last.
        assertEquals(SubraceLogic.RitualEligibility.MISSING_OFFERINGS,
                SubraceLogic.ritualEligibility(false, false, true, false));
    }

    @Test
    void ritualNightWindow() {
        // Default window: vanilla night, 13000-23000 inclusive.
        assertFalse(SubraceLogic.ritualNight(12000, 13000, 23000));
        assertTrue(SubraceLogic.ritualNight(13000, 13000, 23000));
        assertTrue(SubraceLogic.ritualNight(18000, 13000, 23000));
        assertTrue(SubraceLogic.ritualNight(23000, 13000, 23000));
        assertFalse(SubraceLogic.ritualNight(23500, 13000, 23000));
        assertFalse(SubraceLogic.ritualNight(0, 13000, 23000));
    }

    @Test
    void ritualOfferingsPresentAndMissing() {
        var required = java.util.Map.of("ROTTEN_FLESH", 16, "FERMENTED_SPIDER_EYE", 4, "GHAST_TEAR", 1);
        var full = java.util.Map.of("ROTTEN_FLESH", 20, "FERMENTED_SPIDER_EYE", 4, "GHAST_TEAR", 1);
        assertTrue(SubraceLogic.offeringsPresent(full, required));
        assertTrue(SubraceLogic.offeringsMissing(full, required).isEmpty());
        // Short on flesh, missing the tear entirely: both shortfalls named.
        var short_ = java.util.Map.of("ROTTEN_FLESH", 10, "FERMENTED_SPIDER_EYE", 4);
        assertFalse(SubraceLogic.offeringsPresent(short_, required));
        var missing = SubraceLogic.offeringsMissing(short_, required);
        assertEquals(6, missing.get("ROTTEN_FLESH"));
        assertEquals(1, missing.get("GHAST_TEAR"));
        assertFalse(missing.containsKey("FERMENTED_SPIDER_EYE"));
        // Carrying nothing at all fails; an empty requirement list never does.
        assertFalse(SubraceLogic.offeringsPresent(java.util.Map.of(), required));
        assertTrue(SubraceLogic.offeringsPresent(java.util.Map.of(), java.util.Map.of()));
    }

    @Test
    void ritualLineageMarkerSelection() {
        // Only a RITUAL grant writes the ritual (self-sire) marker...
        assertTrue(SubraceLogic.ritualLineage(SubraceLogic.GrantSource.RITUAL));
        for (var s : SubraceLogic.GrantSource.values()) {
            if (s != SubraceLogic.GrantSource.RITUAL) assertFalse(SubraceLogic.ritualLineage(s), s.name());
        }
        // ...and only an ACCIDENTAL_FEEDING grant writes the accidental one.
        assertTrue(SubraceLogic.accidentalLineage(SubraceLogic.GrantSource.ACCIDENTAL_FEEDING));
        assertFalse(SubraceLogic.accidentalLineage(SubraceLogic.GrantSource.RITUAL));
        assertFalse(SubraceLogic.accidentalLineage(SubraceLogic.GrantSource.TURNING));
    }

    // ------------------------------------------------ door 3: the accident

    @Test
    void accidentalChanceAccumulatesPerPriorFeeding() {
        // DESIGN DEFAULT shape: base x (1 + 0.5 x prior feedings in window).
        assertEquals(0.02, SubraceLogic.accidentalChance(0.02, 0, 0.5), 1e-9);
        assertEquals(0.03, SubraceLogic.accidentalChance(0.02, 1, 0.5), 1e-9);
        assertEquals(0.04, SubraceLogic.accidentalChance(0.02, 2, 0.5), 1e-9);
        assertEquals(0.10, SubraceLogic.accidentalChance(0.02, 8, 0.5), 1e-9);
        // Clamps: never negative, never above 1, negative priors read as 0.
        assertEquals(0.02, SubraceLogic.accidentalChance(0.02, -3, 0.5), 1e-9);
        assertEquals(1.0, SubraceLogic.accidentalChance(0.9, 50, 0.5), 1e-9);
        assertEquals(0.0, SubraceLogic.accidentalChance(0.0, 5, 0.5), 1e-9);
    }

    @Test
    void accidentalWindowCountsOnlyFeedingsInsideIt() {
        long now = 10L * 86_400_000L;
        long window = 7L * 86_400_000L;
        var times = java.util.List.of(now - 1_000L, now - 3L * 86_400_000L,
                now - 7L * 86_400_000L, now - 8L * 86_400_000L, now + 5_000L);
        // Inside: 1s ago and 3d ago. Out: exactly at the cutoff, 8d ago, future.
        assertEquals(2, SubraceLogic.countFeedingsInWindow(times, now, window));
        assertEquals(0, SubraceLogic.countFeedingsInWindow(null, now, window));
        assertEquals(0, SubraceLogic.countFeedingsInWindow(java.util.List.of(), now, window));
    }

    @Test
    void survivalRequirementTheDeadDoNotTurn() {
        assertTrue(SubraceLogic.victimSurvives(false, 10.0));
        assertFalse(SubraceLogic.victimSurvives(true, 10.0));   // drained to death
        assertFalse(SubraceLogic.victimSurvives(false, 0.0));   // no health left
        // Even a guaranteed roll cannot turn a dead victim.
        assertFalse(SubraceLogic.accidentalTurnOccurs(0.0, 0.02, 0, 0.5, false, false, false));
        assertTrue(SubraceLogic.accidentalTurnOccurs(0.0, 0.02, 0, 0.5, false, false, true));
    }

    @Test
    void blessingGateMakesTransmissionChanceZero() {
        // A live Faith blessing stops the sickness at ANY accumulation.
        assertFalse(SubraceLogic.accidentalTurnOccurs(0.0, 0.02, 0, 0.5, true, false, true));
        assertFalse(SubraceLogic.accidentalTurnOccurs(0.0, 0.02, 100, 0.5, true, false, true));
        // Unblessed, the same rolls turn.
        assertTrue(SubraceLogic.accidentalTurnOccurs(0.0, 0.02, 100, 0.5, false, false, true));
    }

    @Test
    void accidentalRollUsesAccumulatedChance() {
        // Roll 0.025: misses at 0 priors (chance 0.02), hits at 1 prior (chance 0.03).
        assertFalse(SubraceLogic.accidentalTurnOccurs(0.025, 0.02, 0, 0.5, false, false, true));
        assertTrue(SubraceLogic.accidentalTurnOccurs(0.025, 0.02, 1, 0.5, false, false, true));
        // Already a vampire: never re-rolls.
        assertFalse(SubraceLogic.accidentalTurnOccurs(0.0, 0.02, 0, 0.5, false, true, true));
    }

    @Test
    void stagedOnsetAdvancesOneStagePerDayAndCompletes() {
        long start = 2_000_000_000L;
        long day = 86_400_000L;
        assertEquals(0, SubraceLogic.onsetStage(start, start, 3, day));
        assertEquals(0, SubraceLogic.onsetStage(start, start + day - 1, 3, day));
        assertEquals(1, SubraceLogic.onsetStage(start, start + day, 3, day));
        assertEquals(2, SubraceLogic.onsetStage(start, start + 2 * day, 3, day));
        assertFalse(SubraceLogic.onsetComplete(start, start + 3 * day - 1, 3, day));
        assertTrue(SubraceLogic.onsetComplete(start, start + 3 * day, 3, day));
        assertEquals(3, SubraceLogic.onsetStage(start, start + 30 * day, 3, day)); // clamped
        assertEquals(start + 3 * day, SubraceLogic.onsetCompletesAt(start, 3, day));
        // Inside onset = fresh infection for cure tiering; after, established.
        assertTrue(SubraceLogic.freshInfection(start, start + day, 3, day));
        assertFalse(SubraceLogic.freshInfection(start, start + 3 * day, 3, day));
    }

    @Test
    void accidentalLineageMarkerIsDistinct() {
        // The marker lives on the lineage record (RaceManager.LineageEntry.accidental,
        // persisted as lineage.<uuid>.accidental); the grant source is its own door.
        assertNotNull(SubraceLogic.GrantSource.valueOf("ACCIDENTAL_FEEDING"));
        assertNotEquals(SubraceLogic.GrantSource.TURNING, SubraceLogic.GrantSource.ACCIDENTAL_FEEDING);
    }

    // ------------------------------------------- relapse restore (1.4.1, \u00a7F13.7)

    @Test
    void restoreDecisionIdempotentForCurrentVampire() {
        // Already a vampire: no-op success, with or without a recorded history.
        assertEquals(SubraceLogic.RestoreDecision.ALREADY_VAMPIRE,
                SubraceLogic.restoreDecision(true, true));
        assertEquals(SubraceLogic.RestoreDecision.ALREADY_VAMPIRE,
                SubraceLogic.restoreDecision(true, false));
    }

    @Test
    void restoreDecisionRefusesNoHistory() {
        // Never turned/cured: relapse is not a turning door \u2014 refuse cleanly.
        assertEquals(SubraceLogic.RestoreDecision.NO_HISTORY,
                SubraceLogic.restoreDecision(false, false));
    }

    @Test
    void restoreDecisionRestoresCuredHistory() {
        assertEquals(SubraceLogic.RestoreDecision.RESTORE,
                SubraceLogic.restoreDecision(false, true));
        assertNotNull(SubraceLogic.GrantSource.valueOf("RELAPSE"));
    }

    @Test
    void restoreReappliesBespokeVariants() {
        // The variant is a pure function of (base, subrace): restoring the
        // VAMPIRE subrace re-applies Cursed Treant / Blood Demon exactly,
        // and standard pairs stay standard overlays (\u00a7F13.7 stage-4 text).
        assertEquals("CURSED_TREANT", SubraceLogic.bespokeVariant("TREANT", "VAMPIRE"));
        assertEquals("BLOOD_DEMON", SubraceLogic.bespokeVariant("DEMON", "VAMPIRE"));
        assertEquals("Cursed Treant", SubraceLogic.displayName("Treant", "Vampire",
                SubraceLogic.bespokeVariant("TREANT", "VAMPIRE")));
        assertEquals("Blood Demon", SubraceLogic.displayName("Demon", "Vampire",
                SubraceLogic.bespokeVariant("DEMON", "VAMPIRE")));
        assertNull(SubraceLogic.bespokeVariant("DWARF", "VAMPIRE"));
        assertEquals("VAMPIRE", SubraceLogic.effectiveRaceId("TREANT", "VAMPIRE"));
    }

    @Test
    void relapseStageTraitMappingIsProgressive() {
        // Stage 0: nothing. Stage 1 THE STIRRING: night package only.
        for (var fn : new java.util.function.IntPredicate[]{
                SubraceLogic::relapseNightPackage, SubraceLogic::relapseFeeding,
                SubraceLogic::relapseSunAxis, SubraceLogic::relapseSleepPhantom}) {
            assertFalse(fn.test(0));
        }
        assertTrue(SubraceLogic.relapseNightPackage(1));
        assertFalse(SubraceLogic.relapseFeeding(1));
        assertFalse(SubraceLogic.relapseSunAxis(1));
        assertFalse(SubraceLogic.relapseSleepPhantom(1));
        // Stage 2 THE THIRST: + feeding.
        assertTrue(SubraceLogic.relapseNightPackage(2));
        assertTrue(SubraceLogic.relapseFeeding(2));
        assertFalse(SubraceLogic.relapseSunAxis(2));
        assertFalse(SubraceLogic.relapseSleepPhantom(2));
        // Stage 3 THE SHADOW: + sun axis + sleep/phantom. Stage 4: all (full).
        for (int s : new int[]{3, 4}) {
            assertTrue(SubraceLogic.relapseNightPackage(s));
            assertTrue(SubraceLogic.relapseFeeding(s));
            assertTrue(SubraceLogic.relapseSunAxis(s));
            assertTrue(SubraceLogic.relapseSleepPhantom(s));
        }
        // Clamping + names.
        assertEquals(0, SubraceLogic.clampRelapseStage(-2));
        assertEquals(4, SubraceLogic.clampRelapseStage(99));
        assertEquals("THE STIRRING", SubraceLogic.relapseStageName(1));
        assertEquals("THE THIRST", SubraceLogic.relapseStageName(2));
        assertEquals("THE SHADOW", SubraceLogic.relapseStageName(3));
        assertEquals("FULL RELAPSE", SubraceLogic.relapseStageName(4));
    }
}
