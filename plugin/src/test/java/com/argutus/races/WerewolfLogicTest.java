package com.argutus.races;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The werewolf's pure decisions (1.4.23): mutual exclusion, the moon,
 * the forced state, the diet, the accidental spread, the pack slot,
 * morph precedence, and the homeland synergy seam (Factions 1.6.15).
 */
class WerewolfLogicTest {

    // ------------------------------------------------ mutual exclusion

    @Test
    void mutualExclusionIsByConstruction() {
        assertEquals(SubraceLogic.GrantCheck.GRANT, SubraceLogic.grantCheck(null, "WEREWOLF"));
        assertEquals(SubraceLogic.GrantCheck.GRANT, SubraceLogic.grantCheck(null, "VAMPIRE"));
        assertEquals(SubraceLogic.GrantCheck.ALREADY_CARRIES, SubraceLogic.grantCheck("VAMPIRE", "vampire"));
        assertEquals(SubraceLogic.GrantCheck.ALREADY_CARRIES, SubraceLogic.grantCheck("WEREWOLF", "WEREWOLF"));
        assertEquals(SubraceLogic.GrantCheck.OTHER_CURSE, SubraceLogic.grantCheck("VAMPIRE", "WEREWOLF"));
        assertEquals(SubraceLogic.GrantCheck.OTHER_CURSE, SubraceLogic.grantCheck("WEREWOLF", "VAMPIRE"));
        assertTrue(SubraceLogic.otherCurseBlocks("VAMPIRE", "WEREWOLF"));
        assertFalse(SubraceLogic.otherCurseBlocks("WEREWOLF", "WEREWOLF"));
        assertFalse(SubraceLogic.otherCurseBlocks(null, "WEREWOLF"));
    }

    @Test
    void effectiveRaceReadsWerewolf() {
        assertEquals("WEREWOLF", SubraceLogic.effectiveRaceId("DWARF", "WEREWOLF"));
        assertEquals("WEREWOLF", SubraceLogic.effectiveRaceId("ELF", "werewolf"));
        assertEquals("WEREWOLF", SubraceLogic.effectiveRaceId(null, "WEREWOLF"));
        assertEquals("VAMPIRE", SubraceLogic.effectiveRaceId("DWARF", "VAMPIRE"));
        assertEquals("DWARF", SubraceLogic.effectiveRaceId("DWARF", null));
    }

    @Test
    void werewolfHasNoBespokeVariants() {
        for (Race base : Race.values()) {
            assertNull(SubraceLogic.bespokeVariant(base.name(), "WEREWOLF"), base.name());
            assertFalse(SubraceLogic.isBespoke(base.name(), "WEREWOLF"), base.name());
        }
        // Vampire bespoke variants are untouched.
        assertEquals("CURSED_TREANT", SubraceLogic.bespokeVariant("TREANT", "VAMPIRE"));
        assertEquals("BLOOD_DEMON", SubraceLogic.bespokeVariant("DEMON", "VAMPIRE"));
    }

    @Test
    void bestowDecisionRefusesOtherCurse() {
        assertEquals(SubraceLogic.BestowalDecision.OTHER_CURSE,
                SubraceLogic.bestowDecision(false, true, true, false, false, true));
        assertEquals(SubraceLogic.BestowalDecision.GRANT,
                SubraceLogic.bestowDecision(false, false, true, false, false, true));
        assertEquals(SubraceLogic.BestowalDecision.ALREADY_VAMPIRE,
                SubraceLogic.bestowDecision(true, true, true, false, false, true));
        // The vampire-shaped decision is unchanged by the generalization.
        assertEquals(SubraceLogic.BestowalDecision.GRANT,
                SubraceLogic.bestowalDecision(false, true, false, false, true));
        assertEquals(SubraceLogic.BestowalDecision.ALREADY_VAMPIRE,
                SubraceLogic.bestowalDecision(true, true, false, false, true));
    }

    // ---------------------------------------------------------- the moon

    @Test
    void moonPhaseMath() {
        assertEquals(0, WerewolfLogic.moonPhase(0));
        assertEquals(0, WerewolfLogic.moonPhase(13000)); // dusk of day 0: still phase 0
        assertEquals(1, WerewolfLogic.moonPhase(24000));
        assertEquals(7, WerewolfLogic.moonPhase(7 * 24000L));
        assertEquals(0, WerewolfLogic.moonPhase(8 * 24000L)); // the cycle wraps
        assertTrue(WerewolfLogic.isFullMoon(18000));
        assertFalse(WerewolfLogic.isFullMoon(24000 + 18000));
    }

    @Test
    void nightWindow() {
        assertTrue(WerewolfLogic.isNight(13000));
        assertTrue(WerewolfLogic.isNight(18000));
        assertTrue(WerewolfLogic.isNight(23000));
        assertFalse(WerewolfLogic.isNight(12000));
        assertFalse(WerewolfLogic.isNight(0));
        assertFalse(WerewolfLogic.isNight(6000));
    }

    @Test
    void forcedOnlyOnFullMoonNightsInSkyWorlds() {
        long fullMoonDusk = 13000;                 // day 0, phase 0, night begins
        long fullMoonDay = 6000;                   // day 0, phase 0, daytime
        long otherMoonDusk = 24000 + 13000;        // day 1, phase 1
        assertTrue(WerewolfLogic.forced(WerewolfLogic.Sky.WITH_SKY, fullMoonDusk));
        assertTrue(WerewolfLogic.forced(WerewolfLogic.Sky.WITH_SKY, 18000));
        assertFalse(WerewolfLogic.forced(WerewolfLogic.Sky.WITH_SKY, fullMoonDay));
        assertFalse(WerewolfLogic.forced(WerewolfLogic.Sky.WITH_SKY, otherMoonDusk));
        // Worlds without a sky/moon NEVER force — Nether and End included.
        assertFalse(WerewolfLogic.forced(WerewolfLogic.Sky.NO_SKY, fullMoonDusk));
        assertEquals(WerewolfLogic.Sky.WITH_SKY, WerewolfLogic.skyOf("NORMAL"));
        assertEquals(WerewolfLogic.Sky.NO_SKY, WerewolfLogic.skyOf("NETHER"));
        assertEquals(WerewolfLogic.Sky.NO_SKY, WerewolfLogic.skyOf("THE_END"));
    }

    @Test
    void dawnReleasesTheFlagNotTheForm() {
        // Forced at full-moon dusk; at dawn (time 0 of the next day is
        // phase 1 daytime) the flag clears. The decision is only about
        // the FLAG — the form remaining is MorphManager's standing state.
        assertTrue(WerewolfLogic.dawnReleases(true, WerewolfLogic.Sky.WITH_SKY, 24000 + 6000, 13000, 23000));
        assertFalse(WerewolfLogic.dawnReleases(true, WerewolfLogic.Sky.WITH_SKY, 18000, 13000, 23000));
        assertFalse(WerewolfLogic.dawnReleases(false, WerewolfLogic.Sky.WITH_SKY, 24000 + 6000, 13000, 23000));
        assertTrue(WerewolfLogic.unmorphRefused(true));
        assertFalse(WerewolfLogic.unmorphRefused(false));
    }

    @Test
    void sleepRefusedOnlyOnForcedNights() {
        assertTrue(WerewolfLogic.sleepRefused(true, WerewolfLogic.Sky.WITH_SKY, 18000));
        assertFalse(WerewolfLogic.sleepRefused(true, WerewolfLogic.Sky.WITH_SKY, 24000 + 18000)); // other moon
        assertFalse(WerewolfLogic.sleepRefused(true, WerewolfLogic.Sky.WITH_SKY, 6000));          // day
        assertFalse(WerewolfLogic.sleepRefused(true, WerewolfLogic.Sky.NO_SKY, 18000));           // no moon
        assertFalse(WerewolfLogic.sleepRefused(false, WerewolfLogic.Sky.WITH_SKY, 18000));        // not a werewolf
    }

    @Test
    void wolfReadsHostileOnlyWhileForced() {
        assertTrue(WerewolfLogic.wolfReadsHostile(true));
        assertFalse(WerewolfLogic.wolfReadsHostile(false));
        assertTrue(MorphLogic.readsHostile(MorphForm.WOLF, true));
        assertFalse(MorphLogic.readsHostile(MorphForm.WOLF, false));
        assertFalse(MorphLogic.readsHostile(MorphForm.WOLF));
        // The standing hostile forms ignore the flag.
        assertTrue(MorphLogic.readsHostile(MorphForm.BLAZE, false));
        assertTrue(MorphLogic.readsHostile(MorphForm.SKELETON, false));
    }

    // ---------------------------------------------------------- the diet

    @Test
    void dietClassification() {
        assertTrue(WerewolfLogic.isMeat("BEEF"));
        assertTrue(WerewolfLogic.isMeat("cooked_porkchop"));
        assertTrue(WerewolfLogic.isMeat("ROTTEN_FLESH"));
        assertFalse(WerewolfLogic.isMeat("BREAD"));
        assertFalse(WerewolfLogic.isMeat("GOLDEN_CARROT"));
        assertFalse(WerewolfLogic.isMeat(null));
        assertEquals(1.0, WerewolfLogic.foodEffectiveness("COOKED_BEEF", 0.5), 1e-9);
        assertEquals(0.5, WerewolfLogic.foodEffectiveness("BREAD", 0.5), 1e-9);
        assertEquals(0.25, WerewolfLogic.foodEffectiveness("APPLE", 0.25), 1e-9);
    }

    @Test
    void nightDrainAndPackage() {
        assertEquals(1.5, WerewolfLogic.nightDrainMultiplier(true, 0.5), 1e-9);   // the +50% default
        assertEquals(1.0, WerewolfLogic.nightDrainMultiplier(false, 0.5), 1e-9);  // by day, plain
        assertEquals(1.3, WerewolfLogic.nightDrainMultiplier(true, 0.3), 1e-9);
        assertTrue(WerewolfLogic.nightPackageActive(true, false));
        assertTrue(WerewolfLogic.nightPackageActive(false, true));  // the Nether rule
        assertFalse(WerewolfLogic.nightPackageActive(false, false));
    }

    // ------------------------------------------------- accidental spread

    @Test
    void infectionAccruesOnlyForWolfFormMeleeOnPlayers() {
        assertTrue(WerewolfLogic.infectionAccrues(true, true, true, true));
        assertFalse(WerewolfLogic.infectionAccrues(true, false, true, true));  // human form: no
        assertFalse(WerewolfLogic.infectionAccrues(true, true, false, true));  // projectile: no
        assertFalse(WerewolfLogic.infectionAccrues(true, true, true, false));  // mob victim: no
        assertFalse(WerewolfLogic.infectionAccrues(false, true, true, true));  // not a werewolf: no
    }

    @Test
    void infectionChanceMirrorsTheVampireAccident() {
        assertEquals(SubraceLogic.accidentalChance(0.02, 0, 0.5),
                WerewolfLogic.infectionChance(0.02, 0, 0.5), 1e-12);
        assertEquals(0.02, WerewolfLogic.infectionChance(0.02, 0, 0.5), 1e-12);
        assertEquals(0.04, WerewolfLogic.infectionChance(0.02, 2, 0.5), 1e-12);
        assertTrue(WerewolfLogic.infectionTurnOccurs(0.01, 0.02, 0, 0.5, false, false, true));
        assertFalse(WerewolfLogic.infectionTurnOccurs(0.5, 0.02, 0, 0.5, false, false, true));
        assertFalse(WerewolfLogic.infectionTurnOccurs(0.0, 0.02, 0, 0.5, true, false, true));   // blessed
        assertFalse(WerewolfLogic.infectionTurnOccurs(0.0, 0.02, 0, 0.5, false, true, true));   // already cursed
        assertFalse(WerewolfLogic.infectionTurnOccurs(0.0, 0.02, 0, 0.5, false, false, false)); // dead
    }

    // --------------------------------------------------------- pack howl

    @Test
    void packHowlSlotAndTargetRules() {
        assertTrue(WerewolfLogic.packHowlHoldsSlot("WEREWOLF"));
        assertFalse(WerewolfLogic.packHowlHoldsSlot("VAMPIRE"));
        assertFalse(WerewolfLogic.packHowlHoldsSlot(null));
        assertFalse(WerewolfLogic.packTargetAllowed(true));  // never the caster
        assertTrue(WerewolfLogic.packTargetAllowed(false));
        // The slot itself: the subrace's signature wins while carried.
        assertEquals("Pack Howl", SubraceLogic.signatureSpellName("Rally", "WEREWOLF",
                Subrace.WEREWOLF.getSignatureSpellName()));
        assertEquals("Summon Thrall", SubraceLogic.signatureSpellName("Rally", "VAMPIRE",
                Subrace.VAMPIRE.getSignatureSpellName()));
        assertEquals("Rally", SubraceLogic.signatureSpellName("Rally", null, null));
    }

    // --------------------------------------------------- morph precedence

    @Test
    void werewolfMorphPrecedenceOverBaseRace() {
        for (Race base : Race.values()) {
            assertEquals(MorphForm.WOLF, MorphForm.forIdentity(base, false, true), base.name());
            assertEquals(MorphForm.WOLF, MorphForm.forIdentity(base, Subrace.WEREWOLF), base.name());
        }
        assertEquals(MorphForm.WOLF, MorphForm.forIdentity(null, false, true));
        // Vampire precedence is untouched, and the plain mapping stands.
        assertEquals(MorphForm.BAT, MorphForm.forIdentity(Race.TREANT, true, false));
        assertEquals(MorphForm.BEE, MorphForm.forIdentity(Race.TREANT, false, false));
        assertEquals(MorphForm.WOLF, MorphForm.baseForm(Race.WEREWOLF));
        // The wolf is the table's LAST row (appended, never inserted).
        MorphForm[] values = MorphForm.values();
        assertEquals(MorphForm.WOLF, values[values.length - 1]);
        assertEquals(MorphForm.SKELETON, values[values.length - 2]);
    }

    @Test
    void wolfFormTableFacts() {
        assertEquals(20.0, MorphForm.WOLF.formHealth(), 1e-9); // the tamed wolf's pool
        assertEquals(MorphForm.MorphSignature.NONE, MorphForm.WOLF.signature()); // melee only, no projectile
        assertFalse(MorphForm.WOLF.hostile());
        assertFalse(MorphForm.WOLF.flies());
        assertEquals("WOLF", MorphForm.WOLF.entityTypeName());
    }

    @Test
    void werewolfFormAccessAndDefault() {
        // The curse itself is the wolf's unlock.
        assertTrue(MorphLogic.formAccessible(false, MorphForm.WOLF, false, false, true));
        assertFalse(MorphLogic.formAccessible(false, MorphForm.WOLF, false, false, false));
        assertTrue(MorphLogic.formAccessible(true, MorphForm.WOLF, false, false, false));
        // A werewolf's default form is the wolf, like a vampire's is the bat.
        assertEquals(MorphForm.WOLF, MorphLogic.defaultFormPick(false, false, true,
                MorphForm.HORSE, java.util.Set.of(MorphForm.HORSE), MorphForm.HORSE));
        assertEquals(MorphForm.BAT, MorphLogic.defaultFormPick(true, true, false,
                null, java.util.Set.of(), null));
    }

    @Test
    void wolfManifestationRollIsIndependentAndDeterministic() {
        java.util.UUID id = java.util.UUID.fromString("4494dd07-9a8b-491d-a73e-6e85f304a2a6");
        assertEquals(MorphLogic.manifestsWolf(id, 0.07), MorphLogic.manifestsWolf(id, 0.07));
        assertTrue(MorphLogic.manifestsWolf(id, 1.0));
        assertFalse(MorphLogic.manifestsWolf(id, 0.0));
        assertFalse(MorphLogic.manifestsWolf(null, 1.0));
    }

    // ------------------------------------------------- homeland synergy

    @Test
    void homelandStrengthMirrorsFactions() {
        // ETHNOSTATE: state-race member 1.0, anyone else 0.0.
        assertEquals(1.0, WerewolfLogic.homelandStrength("ETHNOSTATE", "werewolf", "werewolf"), 1e-9);
        assertEquals(0.0, WerewolfLogic.homelandStrength("ETHNOSTATE", "werewolf", "elf"), 1e-9);
        // DOMINANT: state-race member 0.5.
        assertEquals(0.5, WerewolfLogic.homelandStrength("DOMINANT", "WEREWOLF", "WEREWOLF"), 1e-9);
        assertEquals(0.0, WerewolfLogic.homelandStrength("DOMINANT", "werewolf", "vampire"), 1e-9);
        // MELTING_POT: any known member race 0.5.
        assertEquals(0.5, WerewolfLogic.homelandStrength("MELTING_POT", null, "werewolf"), 1e-9);
        // Everything else: 0.0.
        assertEquals(0.0, WerewolfLogic.homelandStrength("MIXED", "werewolf", "werewolf"), 1e-9);
        assertEquals(0.0, WerewolfLogic.homelandStrength("FOUNDING", "werewolf", "werewolf"), 1e-9);
        assertEquals(0.0, WerewolfLogic.homelandStrength(null, "werewolf", "werewolf"), 1e-9);
        assertEquals(0.0, WerewolfLogic.homelandStrength("ETHNOSTATE", "werewolf", null), 1e-9);
    }

    @Test
    void werewolfHungerFactorInterpolation() {
        // Factions HomelandSynergy.werewolfHungerFactor: 0.5 at full
        // strength, exactly 0.75 at half strength, 1.0 at none.
        assertEquals(0.5, WerewolfLogic.werewolfHungerFactor(1.0), 1e-9);
        assertEquals(0.75, WerewolfLogic.werewolfHungerFactor(0.5), 1e-9);
        assertEquals(1.0, WerewolfLogic.werewolfHungerFactor(0.0), 1e-9);
        assertEquals(0.5, WerewolfLogic.HOMELAND_FULL_FACTOR, 1e-9);
    }

    @Test
    void homelandPenaltyNeedsWerewolfEffectiveMemberInOwnLand() {
        // The full condition: werewolf-effective + own land + ethnostate.
        assertEquals(0.5, WerewolfLogic.homelandPenaltyFactor(true, true,
                "ETHNOSTATE", "werewolf", "werewolf"), 1e-9);
        assertEquals(0.75, WerewolfLogic.homelandPenaltyFactor(true, true,
                "DOMINANT", "werewolf", "werewolf"), 1e-9);
        // Any leg missing: the full penalty stands.
        assertEquals(1.0, WerewolfLogic.homelandPenaltyFactor(false, true,
                "ETHNOSTATE", "werewolf", "werewolf"), 1e-9); // not werewolf-effective
        assertEquals(1.0, WerewolfLogic.homelandPenaltyFactor(true, false,
                "ETHNOSTATE", "werewolf", "werewolf"), 1e-9); // not in own land
        assertEquals(1.0, WerewolfLogic.homelandPenaltyFactor(true, true,
                "ETHNOSTATE", "vampire", "werewolf"), 1e-9);  // another race's ethnostate
        assertEquals(1.0, WerewolfLogic.homelandPenaltyFactor(true, true,
                "MIXED", "werewolf", "werewolf"), 1e-9);      // no synergy strength
    }

    @Test
    void homelandScalesOnlyThePenalty() {
        // Default extra 0.5: at home full strength the drain is 1.25,
        // not 1.5 — the penalty halved, the base 1.0 untouched.
        assertEquals(1.25, WerewolfLogic.nightDrainMultiplier(true, 0.5, 0.5), 1e-9);
        assertEquals(1.375, WerewolfLogic.nightDrainMultiplier(true, 0.5, 0.75), 1e-9);
        assertEquals(1.5, WerewolfLogic.nightDrainMultiplier(true, 0.5, 1.0), 1e-9);
        assertEquals(1.0, WerewolfLogic.nightDrainMultiplier(false, 0.5, 0.5), 1e-9);
    }

    // ------------------------------------------------------------ sleep

    @Test
    void sleepLogicWerewolfFullMoonDecision() {
        var races = java.util.EnumSet.of(Race.DEMON, Race.TIEFLING);
        assertEquals(SleepLogic.Decision.REFUSE_WEREWOLF_FULL_MOON,
                SleepLogic.decideBed(true, true, false, Race.HUMAN, races,
                        SleepLogic.Env.NORMAL, false, true));
        // Not a full-moon night: the werewolf sleeps exactly as vanilla.
        assertEquals(SleepLogic.Decision.VANILLA,
                SleepLogic.decideBed(true, true, false, Race.HUMAN, races,
                        SleepLogic.Env.NORMAL, false, false));
        // No-sky worlds never refuse on the moon (flag is false there by construction).
        assertEquals(SleepLogic.Decision.VANILLA,
                SleepLogic.decideBed(true, true, false, Race.HUMAN, races,
                        SleepLogic.Env.THE_END, false, true));
    }

    // ------------------------------------------------------------- menu

    @Test
    void werewolfPickModePlumbing() {
        assertEquals(Subrace.WEREWOLF, MenuManager.PickHolder.subraceForMode(MenuManager.PickHolder.Mode.WEREWOLF_SUBRACE));
        assertEquals(Subrace.VAMPIRE, MenuManager.PickHolder.subraceForMode(MenuManager.PickHolder.Mode.VAMPIRE_SUBRACE));
        assertEquals(Subrace.VAMPIRE, MenuManager.PickHolder.subraceForMode(MenuManager.PickHolder.Mode.BASE_CHOICE));
        assertNull(MenuManager.PickHolder.subraceForMode(MenuManager.PickHolder.Mode.NORMAL));
        assertEquals("BACK_TO_NORMAL", MenuManager.pickChromeAction(
                MenuManager.PICK_MODE_BACK_SLOT, MenuManager.PickHolder.Mode.WEREWOLF_SUBRACE));
        // The werewolf entry slot collides with nothing.
        assertTrue(MenuManager.WEREWOLF_SLOT != MenuManager.VAMPIRE_SLOT);
        for (int slot : MenuManager.SLOTS) assertTrue(slot != MenuManager.WEREWOLF_SLOT);
        assertTrue(MenuManager.WEREWOLF_SLOT != MenuManager.PICK_HUB_SLOT);
        assertTrue(MenuManager.WEREWOLF_SLOT != MenuManager.PICK_MODE_BACK_SLOT);
    }
}

/** The Faith 1.2.18 cure-seam contract (kept in its own class below). */
class FaithCureSeamTest {

    @org.junit.jupiter.api.Test
    void werewolfAgainReadsAsFullRelapse() {
        // Faith's cureStateOf: "WEREWOLF_AGAIN" is the stage-4 sibling
        // of "VAMPIRE_AGAIN" — both are full relapses, each naming its
        // own curse for the restore branch.
        org.junit.jupiter.api.Assertions.assertTrue(
                com.argutus.races.hook.FaithHook.isFullRelapseState("WEREWOLF_AGAIN"));
        org.junit.jupiter.api.Assertions.assertTrue(
                com.argutus.races.hook.FaithHook.isFullRelapseState("VAMPIRE_AGAIN"));
        org.junit.jupiter.api.Assertions.assertFalse(
                com.argutus.races.hook.FaithHook.isFullRelapseState("UNCONFIRMED"));
        org.junit.jupiter.api.Assertions.assertFalse(
                com.argutus.races.hook.FaithHook.isFullRelapseState("CURED"));
        org.junit.jupiter.api.Assertions.assertFalse(
                com.argutus.races.hook.FaithHook.isFullRelapseState(null));
        org.junit.jupiter.api.Assertions.assertEquals("WEREWOLF",
                com.argutus.races.hook.FaithHook.fullRelapseSubrace("WEREWOLF_AGAIN"));
        org.junit.jupiter.api.Assertions.assertEquals("VAMPIRE",
                com.argutus.races.hook.FaithHook.fullRelapseSubrace("VAMPIRE_AGAIN"));
        org.junit.jupiter.api.Assertions.assertNull(
                com.argutus.races.hook.FaithHook.fullRelapseSubrace("UNCONFIRMED"));
    }
}
