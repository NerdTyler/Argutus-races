package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The morph decisions (1.4.17): the manifestation roll (deterministic,
 * stored once, sane distribution), the gate (stored unlock OR the
 * vampire sire line — and NO cooldown anywhere), the church rite and
 * founder-designation verdicts, the scale save/restore split, the
 * slow hunger burn, beacon visibility, and the mob-reaction reads.
 */
class MorphLogicTest {

    // ------------------------------------------------------- manifestation

    @Test
    void manifestationRollIsDeterministic() {
        // The same character rolls the same value on every call, on
        // every server, forever — the stored fact can never disagree
        // with a recomputation.
        for (int i = 0; i < 200; i++) {
            UUID id = UUID.randomUUID();
            assertEquals(MorphLogic.manifestationValue(id), MorphLogic.manifestationValue(id), 0.0);
            assertEquals(MorphLogic.manifests(id, 0.07), MorphLogic.manifests(id, 0.07));
        }
    }

    @Test
    void manifestationChanceEdges() {
        UUID id = UUID.fromString("4494dd07-9a8b-491d-a73e-6e85f304a2a6");
        assertFalse(MorphLogic.manifests(id, 0.0));
        assertTrue(MorphLogic.manifests(id, 1.0));
        assertFalse(MorphLogic.manifests(null, 1.0));
        // NaN config reads as no chance, never as a crash or a free pass.
        assertFalse(MorphLogic.manifests(id, Double.NaN));
    }

    @Test
    void manifestationDistributionIsSane() {
        int n = 20_000;
        int hits = 0;
        for (int i = 0; i < n; i++) {
            if (MorphLogic.manifests(new UUID(0xA17EL, i), 0.07)) hits++;
        }
        double rate = (double) hits / n;
        assertTrue(rate > 0.05 && rate < 0.09, "7% roll landed at " + rate);
    }

    // ------------------------------------------------------------- the gate

    @Test
    void gateAcceptsStoredUnlockForAnyone() {
        assertTrue(MorphLogic.canMorph(true, false, false));
        assertTrue(MorphLogic.canMorph(true, true, false));
    }

    @Test
    void gateAcceptsTheSireLineForVampiresOnly() {
        assertTrue(MorphLogic.canMorph(false, true, true));
        // The lineage channel is a VAMPIRE channel: a non-vampire with a
        // "sire line" input gains nothing from it.
        assertFalse(MorphLogic.canMorph(false, false, true));
        assertFalse(MorphLogic.canMorph(false, true, false));
        assertFalse(MorphLogic.canMorph(false, false, false));
    }

    @Test
    void sireLineIsALiveCheckNotASnapshot() {
        // The gate takes the sire's CURRENT holding as an input: the
        // moment the sire's unlock lands, the progeny's gate opens;
        // were it ever revoked, the gate would close again. Nothing is
        // copied onto the progeny's record by this decision.
        boolean sireHolds = false;
        assertFalse(MorphLogic.canMorph(false, true, sireHolds));
        sireHolds = true;
        assertTrue(MorphLogic.canMorph(false, true, sireHolds));
        sireHolds = false;
        assertFalse(MorphLogic.canMorph(false, true, sireHolds));
    }

    @Test
    void shiftingHasNoCooldown() {
        // Tyler's ruling: flickering is allowed. The gate function
        // takes NO time input at all — the same facts decide the same
        // way at any instant, so back-to-back shifts can never be
        // refused by a clock.
        assertEquals(MorphLogic.canMorph(true, false, false), MorphLogic.canMorph(true, false, false));
        assertEquals(MorphLogic.canMorph(false, true, true), MorphLogic.canMorph(false, true, true));
        for (var m : MorphLogic.class.getDeclaredMethods()) {
            for (var p : m.getParameterTypes()) {
                assertFalse(p == long.class && m.getName().equals("canMorph"),
                        "canMorph must not take a time parameter");
            }
        }
    }

    // ---------------------------------------------------------------- rite

    @Test
    void riteGrantsTheChurchsFormToAnySupplicant() {
        // Per-form: the church bestows ITS trait's form, whatever the
        // seeker's race — the seeker needs no shape of their own.
        assertEquals(MorphLogic.RiteDecision.GRANT,
                MorphLogic.riteDecision(true, true, false, false, false, true));
    }

    @Test
    void riteGrantsAtAVampireChurchWithoutDesignatedTrait() {
        // Channel 4: founder-stamped church, founder holds the bat —
        // the rite bestows the bat on a vampire with no trait set.
        assertEquals(MorphLogic.RiteDecision.VAMPIRE_BESTOWS,
                MorphLogic.riteDecision(true, false, false, true, false, true));
    }

    @Test
    void riteRefusalsInOrder() {
        // No church near beats everything.
        assertEquals(MorphLogic.RiteDecision.NO_CHURCH,
                MorphLogic.riteDecision(false, true, false, true, false, true));
        // Already holding the form on offer settles it (trait door...).
        assertEquals(MorphLogic.RiteDecision.ALREADY_UNLOCKED,
                MorphLogic.riteDecision(true, true, true, false, false, false));
        // (...and the vampire-church door).
        assertEquals(MorphLogic.RiteDecision.ALREADY_UNLOCKED,
                MorphLogic.riteDecision(true, false, false, true, true, true));
        // A church that teaches nothing for this seeker.
        assertEquals(MorphLogic.RiteDecision.TRAIT_MISMATCH,
                MorphLogic.riteDecision(true, false, false, false, false, true));
        // Right church, empty hands (both doors).
        assertEquals(MorphLogic.RiteDecision.MISSING_OFFERINGS,
                MorphLogic.riteDecision(true, true, false, false, false, false));
        assertEquals(MorphLogic.RiteDecision.MISSING_OFFERINGS,
                MorphLogic.riteDecision(true, false, false, true, false, false));
    }

    @Test
    void batRollIsIndependentOfTheBaseRoll() {
        // The two rolls are separate functions of the UUID: over a
        // population, each manifests near the configured chance, and
        // knowing one outcome must not determine the other.
        int base = 0, bat = 0, both = 0, n = 20_000;
        for (int i = 0; i < n; i++) {
            UUID id = new UUID(0xB17L + i, 0xCA7L - i);
            boolean b = MorphLogic.manifests(id, 0.07);
            boolean v = MorphLogic.manifestsBat(id, 0.07);
            if (b) base++;
            if (v) bat++;
            if (b && v) both++;
        }
        assertTrue(base > n * 0.05 && base < n * 0.09, "base roll near 7%: " + base);
        assertTrue(bat > n * 0.05 && bat < n * 0.09, "bat roll near 7%: " + bat);
        assertTrue(both > 0 && both < base / 4, "overlap is chance-level, not coupled: " + both);
        UUID id = UUID.randomUUID();
        assertEquals(MorphLogic.manifestsBat(id, 0.5), MorphLogic.manifestsBat(id, 0.5),
                "the bat roll is deterministic");
    }

    @Test
    void defaultFormRuleVampireBatFirst() {
        java.util.Set<MorphForm> held = java.util.EnumSet.of(MorphForm.BEE, MorphForm.BAT);
        // A vampire with the bat accessible takes the bat, always.
        assertEquals(MorphForm.BAT, MorphLogic.defaultFormPick(true, true, MorphForm.BEE, held, MorphForm.BEE));
        // Without bat access: last-used, then native, then any held.
        assertEquals(MorphForm.BEE, MorphLogic.defaultFormPick(true, false, MorphForm.BEE, held, MorphForm.HORSE));
        assertEquals(MorphForm.HORSE, MorphLogic.defaultFormPick(false, false, null,
                java.util.EnumSet.of(MorphForm.HORSE, MorphForm.BEE), MorphForm.HORSE));
        assertEquals(MorphForm.BEE, MorphLogic.defaultFormPick(false, false, null,
                java.util.EnumSet.of(MorphForm.BEE), MorphForm.HORSE));
        assertNull(MorphLogic.defaultFormPick(false, false, null, java.util.Set.of(), MorphForm.HORSE));
        // Sire-line-only vampire: bat accessible with NOTHING stored.
        assertEquals(MorphForm.BAT, MorphLogic.defaultFormPick(true, true, null, java.util.Set.of(), MorphForm.BEE));
    }

    @Test
    void perFormAccessSireLineGatesOnlyTheBat() {
        assertTrue(MorphLogic.formAccessible(false, MorphForm.BAT, true, true));
        assertFalse(MorphLogic.formAccessible(false, MorphForm.BEE, true, true),
                "a treant-vampire's sire line never lends the bee");
        assertFalse(MorphLogic.formAccessible(false, MorphForm.BAT, false, true),
                "no sire line for the non-vampire");
        assertTrue(MorphLogic.formAccessible(true, MorphForm.BEE, false, false),
                "a stored grant is a stored grant, any form");
    }

    @Test
    void formPoolAbsorbsThenSpillsExcessOnly() {
        // Tyler's CONFIRMED form-health law: pool first, break at
        // zero, excess alone reaches the player.
        double[] r = MorphLogic.poolAbsorb(6, 4);
        assertEquals(2.0, r[0]);
        assertEquals(0.0, r[1]);
        r = MorphLogic.poolAbsorb(6, 6);
        assertEquals(0.0, r[0]);
        assertEquals(0.0, r[1], "an exactly-lethal blow leaves nothing to spill");
        r = MorphLogic.poolAbsorb(6, 9.5);
        assertEquals(0.0, r[0]);
        assertEquals(3.5, r[1], "only the excess reaches the player");
        r = MorphLogic.poolAbsorb(100, 12);
        assertEquals(88.0, r[0], "the golem's pool is a genuine tank");
        assertEquals(0.0, r[1]);
        r = MorphLogic.poolAbsorb(3, 0);
        assertEquals(3.0, r[0]);
        assertEquals(0.0, r[1]);
    }

    @Test
    void perFormDenialNamesTheShapeAndTheDoors() {
        String line = MorphLogic.formDenialLine(MorphForm.DOLPHIN, false, false);
        assertTrue(line.contains("Dolphin") && line.contains("not yours"), line);
        // A vampire asking for the bat gets the LINE message, not the generic one.
        assertEquals(MorphLogic.denialLine(MorphLogic.DenialKind.LINE_DOES_NOT_CARRY),
                MorphLogic.formDenialLine(MorphForm.BAT, true, true));
        assertEquals(MorphLogic.denialLine(MorphLogic.DenialKind.NO_LINE_TO_CARRY),
                MorphLogic.formDenialLine(MorphForm.BAT, true, false));
        // A non-vampire asking for the bat gets the generic shape line.
        assertTrue(MorphLogic.formDenialLine(MorphForm.BAT, false, false).contains("shape of the Bat"));
    }

    @Test
    void designationNeedsTheFounderHoldingTheShape() {
        assertEquals(MorphLogic.DesignateDecision.OK,
                MorphLogic.designateDecision(true, true, true, true));
        assertEquals(MorphLogic.DesignateDecision.NOT_FOUNDER,
                MorphLogic.designateDecision(false, true, true, true));
        assertEquals(MorphLogic.DesignateDecision.NO_FORM,
                MorphLogic.designateDecision(true, false, true, true));
        // Merely BEING the shape is not enough — the founder must HOLD
        // the unlock ("from forms the founder personally holds").
        assertEquals(MorphLogic.DesignateDecision.NOT_UNLOCKED,
                MorphLogic.designateDecision(true, true, false, true));
        // The NPC-founder gate binds after the holding checks.
        assertEquals(MorphLogic.DesignateDecision.FOUNDER_GATED,
                MorphLogic.designateDecision(true, true, true, false));
    }

    @Test
    void denialKindsRouteByShapeBloodAndLine() {
        // Tyler's messaging ruling: a locked player is always told, and
        // the telling names the actual blocker.
        assertEquals(MorphLogic.DenialKind.NO_SHAPE, MorphLogic.denialFor(false, false, false));
        assertEquals(MorphLogic.DenialKind.NO_SHAPE, MorphLogic.denialFor(false, true, true));
        assertEquals(MorphLogic.DenialKind.NOT_BORN, MorphLogic.denialFor(true, false, false));
        assertEquals(MorphLogic.DenialKind.NOT_BORN, MorphLogic.denialFor(true, false, true));
        assertEquals(MorphLogic.DenialKind.LINE_DOES_NOT_CARRY, MorphLogic.denialFor(true, true, true));
        assertEquals(MorphLogic.DenialKind.NO_LINE_TO_CARRY, MorphLogic.denialFor(true, true, false));
    }

    @Test
    void denialLinesAreBornWithItAndNameNoDirectory() {
        // The exact shipped strings (Tyler asked for them verbatim in the report).
        assertEquals("You have no shape to take — you have no race yet.",
                MorphLogic.denialLine(MorphLogic.DenialKind.NO_SHAPE));
        assertEquals("No second shape stirs in you. The gift is not learned and cannot be made "
                + "— it is born in the blood, and you were not born with it. What birth withheld, "
                + "faith may yet grant: the churches keep rites that wake shapes in the willing.",
                MorphLogic.denialLine(MorphLogic.DenialKind.NOT_BORN));
        assertEquals("Your line does not carry the gift. A sire passes only what "
                + "their own blood holds — and the bat is not in theirs to give. What lineage "
                + "denies, faith may grant: a church that carries the bat can bestow it.",
                MorphLogic.denialLine(MorphLogic.DenialKind.LINE_DOES_NOT_CARRY));
        assertEquals("You have no sire — no line whose blood could have carried the "
                + "gift to you — and it was not born in yours. What birth and lineage both "
                + "withhold, faith may grant: a church that carries the bat can bestow it.",
                MorphLogic.denialLine(MorphLogic.DenialKind.NO_LINE_TO_CARRY));
        // The omen framing: in the blood since birth, only now stirring.
        assertEquals("It has been in your blood since the day you were born. "
                + "It is only now stirring awake.", MorphLogic.OMEN_FRAMING);
        // No-directory rule: no line names a holder, a church, or a trait-holder.
        for (MorphLogic.DenialKind kind : MorphLogic.DenialKind.values()) {
            String line = MorphLogic.denialLine(kind);
            assertFalse(line.contains("Cult"), "denial lines never name a church: " + kind);
        }
    }

    @Test
    void npcFounderGateBindsOnlyCitizensInPlayerFactions() {
        // Tyler's narrowing: founder-agnostic, but NPC-founded trait
        // churches live only in NPC factions.
        assertTrue(MorphLogic.founderGatePermits(false, false)); // player founder, any faction
        assertTrue(MorphLogic.founderGatePermits(false, true));
        assertTrue(MorphLogic.founderGatePermits(true, true));   // citizen, NPC-led faction
        assertFalse(MorphLogic.founderGatePermits(true, false)); // citizen, player-led (or unreadable): closed
    }

    // --------------------------------------------------------- scale/restore

    @Test
    void morphScaleFallsBackToTheTable() {
        assertEquals(0.5, MorphLogic.morphScale(MorphForm.BAT, Double.NaN), 1e-9);
        assertEquals(0.5, MorphLogic.morphScale(MorphForm.BAT, 0.0), 1e-9);
        assertEquals(0.5, MorphLogic.morphScale(MorphForm.BAT, -2.0), 1e-9);
        assertEquals(0.42, MorphLogic.morphScale(MorphForm.BAT, 0.42), 1e-9);
        assertEquals(1.5, MorphLogic.morphScale(MorphForm.IRON_GOLEM, Double.NaN), 1e-9);
        assertEquals(1.0, MorphLogic.morphScale(null, 0.5), 1e-9);
    }

    @Test
    void restoreScaleIsTheRaceHeightUntouchedByMorph() {
        // Save/restore split: entering a form writes morphScale; exiting
        // restores RaceScale.resolve(race, heights-config) — a function
        // that takes no morph input at all, so the restore can never
        // leak the shape's size into the person's height.
        for (Race race : Race.values()) {
            double restored = RaceScale.resolve(race, Double.NaN);
            assertEquals(RaceScale.defaultScale(race), restored, 1e-9, race.name());
        }
        // The dwarf pair, the ruling's own example: 0.85 out, 1.5 in, 0.85 back.
        assertEquals(0.85, RaceScale.resolve(Race.DWARF, Double.NaN), 1e-9);
        assertEquals(1.5, MorphLogic.morphScale(MorphForm.IRON_GOLEM, Double.NaN), 1e-9);
    }

    // ----------------------------------------------------------------- burn

    @Test
    void hungerBurnIsSlow() {
        long perPoint = 12L * 60_000L; // the shipped default: 12 minutes a point
        // One hour in form costs five points — not the Aarakocra burn
        // (a point every 3 seconds, which would be 1200).
        assertEquals(5, MorphLogic.foodPointsBurned(60L * 60_000L, perPoint));
        // A full bar (20 points) sustains roughly four hours.
        assertEquals(20, MorphLogic.foodPointsBurned(4L * 60L * 60_000L, perPoint));
        assertEquals(0, MorphLogic.foodPointsBurned(0, perPoint));
        assertEquals(0, MorphLogic.foodPointsBurned(60_000, 0));
    }

    // --------------------------------------------------------------- beacons

    @Test
    void beaconNeedsBothSwitches() {
        assertTrue(MorphLogic.beaconVisible(true, true));
        assertFalse(MorphLogic.beaconVisible(true, false));  // player toggle off
        assertFalse(MorphLogic.beaconVisible(false, true));  // founder never lit it
        assertFalse(MorphLogic.beaconVisible(false, false));
    }

    // ------------------------------------------------------ the world's eyes

    @Test
    void mobTargetingOfThePlayerIsSuppressed() {
        // Natural targeting of a morphed player: suppressed, every reason.
        assertTrue(MorphLogic.suppressMobTarget(true, false));
        // A plugin's deliberate CUSTOM target is not ours to suppress.
        assertFalse(MorphLogic.suppressMobTarget(true, true));
        // An unmorphed player is targeted exactly as vanilla decides.
        assertFalse(MorphLogic.suppressMobTarget(false, false));
    }

    @Test
    void batProxyIsAwakeWheneverItsPlayerIsAirborne() {
        // Airborne — flying, falling, leaping: the shape reads AWAKE,
        // never the roosting hang (1.4.19 regression: a bat proxy's
        // resting flag was never synced, so it hung upside down in
        // mid-flight).
        assertTrue(MorphLogic.batAwake(false));
        // Standing on the ground: the shape may rest, as it spawned.
        assertFalse(MorphLogic.batAwake(true));
    }

    @Test
    void hostileReadIsTheGuardRead() {
        assertTrue(MorphLogic.readsHostile(MorphForm.BLAZE));
        assertTrue(MorphLogic.readsHostile(MorphForm.HOGLIN));
        assertTrue(MorphLogic.readsHostile(MorphForm.SKELETON));
        assertFalse(MorphLogic.readsHostile(MorphForm.IRON_GOLEM));
        assertFalse(MorphLogic.readsHostile(MorphForm.BAT));
        assertFalse(MorphLogic.readsHostile(null));
    }

    @Test
    void skeletonShapeNeverBurnsInDaylight() {
        // Tyler's ruling (1.4.22): "Add the skeleton with no burn."
        assertTrue(MorphLogic.daylightBurnExempt(MorphForm.SKELETON));
        // No other shape carries the exemption — the vampire's sun
        // law is a different rule and this one grants nothing to it.
        for (MorphForm f : MorphForm.values()) {
            if (f != MorphForm.SKELETON) assertFalse(MorphLogic.daylightBurnExempt(f), f.name());
        }
        assertFalse(MorphLogic.daylightBurnExempt(null));
    }

    @Test
    void signatureShotsAreTheFormsOwn() {
        // The two ranged signatures loose their own kind of shot.
        assertTrue(MorphLogic.signatureShot(MorphForm.BLAZE, "SMALL_FIREBALL"));
        assertTrue(MorphLogic.signatureShot(MorphForm.SKELETON, "ARROW"));
        // Crossed wires loose nothing: the skeleton throws no
        // fireballs, the blaze shoots no arrows.
        assertFalse(MorphLogic.signatureShot(MorphForm.SKELETON, "SMALL_FIREBALL"));
        assertFalse(MorphLogic.signatureShot(MorphForm.BLAZE, "ARROW"));
        // Forms without a ranged signature loose nothing at all.
        assertFalse(MorphLogic.signatureShot(MorphForm.IRON_GOLEM, "ARROW"));
        assertFalse(MorphLogic.signatureShot(MorphForm.BEE, "ARROW"));
        assertFalse(MorphLogic.signatureShot(MorphForm.HORSE, "SMALL_FIREBALL"));
        assertFalse(MorphLogic.signatureShot(null, "ARROW"));
        assertFalse(MorphLogic.signatureShot(MorphForm.SKELETON, null));
        assertFalse(MorphLogic.signatureShot(null, null));
    }

    // ------------------------------------------------------- the hidden body

    @Test
    void hidePairsCoverEveryWitnessButNeverTheSelf() {
        UUID bat = UUID.randomUUID();
        UUID witness = UUID.randomUUID();
        UUID bystander = UUID.randomUUID();
        Set<MorphLogic.HidePair> pairs = MorphLogic.hidePairs(
                List.of(bat, witness, bystander), Set.of(bat));
        // The bat is hidden from both witnesses — and from nobody else:
        // no self-pair, and no pairs among the unmorphed.
        assertEquals(Set.of(new MorphLogic.HidePair(witness, bat),
                new MorphLogic.HidePair(bystander, bat)), pairs);
    }

    @Test
    void hidePairsDoNotCareWhoArrivedFirst() {
        // The 1.4.20 regression shape: the hide must be a function of
        // the two live sets alone, so morph-before-join and
        // join-before-morph — and world change, respawn, relog, which
        // only shuffle HOW the sets were reached — all demand exactly
        // the same hides.
        UUID a = UUID.randomUUID();
        UUID b = UUID.randomUUID();
        UUID c = UUID.randomUUID();
        Set<MorphLogic.HidePair> expected = Set.of(
                new MorphLogic.HidePair(b, a), new MorphLogic.HidePair(c, a),
                new MorphLogic.HidePair(a, c), new MorphLogic.HidePair(b, c));
        assertEquals(expected, MorphLogic.hidePairs(List.of(a, b, c), Set.of(a, c)));
        assertEquals(expected, MorphLogic.hidePairs(List.of(c, b, a), Set.of(c, a)));
    }

    @Test
    void hidePairsTolerateEmptyAndNullSets() {
        UUID a = UUID.randomUUID();
        assertTrue(MorphLogic.hidePairs(List.of(), Set.of(a)).isEmpty());
        assertTrue(MorphLogic.hidePairs(List.of(a), Set.of()).isEmpty());
        assertTrue(MorphLogic.hidePairs(null, Set.of(a)).isEmpty());
        assertTrue(MorphLogic.hidePairs(List.of(a), null).isEmpty());
        // A lone morphed player hides from no one.
        assertTrue(MorphLogic.hidePairs(List.of(a), Set.of(a)).isEmpty());
    }

    @Test
    void invisibilitySkinRefreshesWhenAbsentOrNearlySpent() {
        // Absent: refresh, whatever the (meaningless) remainder says.
        assertTrue(MorphLogic.invisibilityNeedsRefresh(false, 0L));
        assertTrue(MorphLogic.invisibilityNeedsRefresh(false, 20L * 60 * 60));
        // Present but inside the last half minute: refresh.
        assertTrue(MorphLogic.invisibilityNeedsRefresh(true, 20L * 30 - 1));
        // Present with time in hand: leave it alone.
        assertFalse(MorphLogic.invisibilityNeedsRefresh(true, 20L * 30));
        assertFalse(MorphLogic.invisibilityNeedsRefresh(true, 20L * 60 * 60));
    }

    // ------------------------------------------------- proxy damage routing

    @Test
    void proxyPositioningArtifactsNeverRoute() {
        // The glue's own artifacts (Tyler, 2026-12-06: damage "whenever
        // i get too close to a block"): the proxy did not choose its
        // position, so these never bleed the pool.
        assertFalse(MorphLogic.proxyDamageRoutes("SUFFOCATION"));
        assertFalse(MorphLogic.proxyDamageRoutes("CONTACT"));
    }

    @Test
    void proxyGenuineHitsAlwaysRoute() {
        // The world hitting the animal routes, exactly as the combat
        // ruling prescribes — attacks and projectiles above all, and
        // fire by Tyler's explicit word.
        for (String cause : List.of("ENTITY_ATTACK", "ENTITY_SWEEP_ATTACK", "PROJECTILE",
                "FIRE", "FIRE_TICK", "LAVA", "CAMPFIRE", "HOT_FLOOR",
                "FALL", "DROWNING", "MAGIC", "POISON", "WITHER", "LIGHTNING",
                "FALLING_BLOCK", "THORNS", "FREEZE", "CUSTOM")) {
            assertTrue(MorphLogic.proxyDamageRoutes(cause), cause + " must route");
        }
    }

    // ------------------------------------------------- the self-exclusion

    @Test
    void ownProxyIsNeverTheAttackersTarget() {
        UUID tyler = UUID.fromString("4494dd07-9a8b-491d-a73e-6e85f304a2a6");
        UUID other = UUID.fromString("7c524147-1743-44fb-bec6-9841fe058b7f");
        // The attacker's own proxy (registered owner == attacker):
        // excluded, always — the golem's swing cannot eat the golem.
        assertTrue(MorphLogic.ownProxyStrike(tyler, tyler));
        assertTrue(MorphLogic.ownProxyStrike(other, other));
        // Another player's proxy: NOT excluded — striking someone
        // else's shape works exactly as it always has.
        assertFalse(MorphLogic.ownProxyStrike(tyler, other));
        assertFalse(MorphLogic.ownProxyStrike(other, tyler));
        // No proxy at all (an ordinary mob or player victim carries
        // no registered owner): never excluded.
        assertFalse(MorphLogic.ownProxyStrike(tyler, null));
        // No attacker: never excluded.
        assertFalse(MorphLogic.ownProxyStrike(null, tyler));
        assertFalse(MorphLogic.ownProxyStrike(null, null));
    }
}
