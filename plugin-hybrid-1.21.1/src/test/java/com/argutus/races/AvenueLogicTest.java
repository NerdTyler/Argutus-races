package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The nine additional avenues' gating logic (1.4.17 expansion):
 * mentorship's teacher-side cost, NPC initiation, site geometry,
 * faction honor's leadership gate, the deep drink's eligibility,
 * feat completion, and the relic table. Every decision is pure —
 * the Bukkit legs only gather inputs and land grants.
 */
class AvenueLogicTest {

    @Test
    void mentorshipCostsTheTeacher() {
        assertEquals(AvenueLogic.TeachDecision.OK,
                AvenueLogic.teachDecision(true, false, true, false, true));
        assertEquals(AvenueLogic.TeachDecision.DISABLED,
                AvenueLogic.teachDecision(false, false, true, false, true));
        assertEquals(AvenueLogic.TeachDecision.SELF,
                AvenueLogic.teachDecision(true, true, true, false, true));
        assertEquals(AvenueLogic.TeachDecision.TEACHER_LACKS_FORM,
                AvenueLogic.teachDecision(true, false, false, false, true));
        assertEquals(AvenueLogic.TeachDecision.TARGET_HAS_FORM,
                AvenueLogic.teachDecision(true, false, true, true, true));
        // The faucet guard: a spent teacher cannot teach again yet.
        assertEquals(AvenueLogic.TeachDecision.ON_COOLDOWN,
                AvenueLogic.teachDecision(true, false, true, false, false));
    }

    @Test
    void npcInitiationMirrorsMentorship() {
        assertEquals(AvenueLogic.InitiateDecision.OK,
                AvenueLogic.initiateDecision(true, true, false, true));
        assertEquals(AvenueLogic.InitiateDecision.CITIZEN_LACKS_FORM,
                AvenueLogic.initiateDecision(true, false, false, true));
        assertEquals(AvenueLogic.InitiateDecision.ON_COOLDOWN,
                AvenueLogic.initiateDecision(true, true, false, false));
        assertEquals(AvenueLogic.InitiateDecision.DISABLED,
                AvenueLogic.initiateDecision(false, true, false, true));
    }

    @Test
    void sitesMatchByWorldAndRadius() {
        List<AvenueLogic.Site> sites = List.of(
                new AvenueLogic.Site(MorphForm.DOLPHIN, "world", 100, 62, -50, 6),
                new AvenueLogic.Site(MorphForm.BAT, "world_nether", 0, 40, 0, 4));
        assertEquals(MorphForm.DOLPHIN, AvenueLogic.siteAt(sites, "world", 103, 63, -48));
        assertNull(AvenueLogic.siteAt(sites, "world", 120, 62, -50), "outside the radius: no site");
        assertNull(AvenueLogic.siteAt(sites, "world", 0, 40, 0), "right point, wrong world");
        assertEquals(MorphForm.BAT, AvenueLogic.siteAt(sites, "world_nether", 0, 40, 0));
        assertNull(AvenueLogic.siteAt(List.of(), "world", 0, 0, 0), "no sites configured: nowhere");
        assertNull(AvenueLogic.siteAt(null, "world", 0, 0, 0));
    }

    @Test
    void factionHonorNeedsTheRecipientsLeader() {
        assertEquals(AvenueLogic.HonorDecision.OK,
                AvenueLogic.honorDecision(true, true, true, false));
        assertEquals(AvenueLogic.HonorDecision.NOT_LEADER,
                AvenueLogic.honorDecision(true, false, true, false));
        assertEquals(AvenueLogic.HonorDecision.LEADER_LACKS_FORM,
                AvenueLogic.honorDecision(true, true, false, false));
        assertEquals(AvenueLogic.HonorDecision.TARGET_HAS_FORM,
                AvenueLogic.honorDecision(true, true, true, true));
        assertEquals(AvenueLogic.HonorDecision.DISABLED,
                AvenueLogic.honorDecision(false, true, true, false));
    }

    @Test
    void deepDrinkEligibilityIsExact() {
        // The one eligible shape: avenue on, drinker bat-less, target
        // a vampire who HOLDS the bat, not the drinker's sire, no debt.
        assertEquals(AvenueLogic.DeepDrinkDecision.ELIGIBLE,
                AvenueLogic.deepDrinkDecision(true, false, true, true, false, false));
        assertEquals(AvenueLogic.DeepDrinkDecision.DRINKER_HAS_BAT,
                AvenueLogic.deepDrinkDecision(true, true, true, true, false, false));
        assertEquals(AvenueLogic.DeepDrinkDecision.TARGET_NOT_CARRIER,
                AvenueLogic.deepDrinkDecision(true, false, true, false, false, false));
        assertEquals(AvenueLogic.DeepDrinkDecision.TARGET_NOT_CARRIER,
                AvenueLogic.deepDrinkDecision(true, false, false, false, false, false),
                "a non-vampire's blood is just feeding, never the deep drink");
        assertEquals(AvenueLogic.DeepDrinkDecision.TARGET_IS_SIRE,
                AvenueLogic.deepDrinkDecision(true, false, true, true, true, false),
                "your sire is the lineage channel, not the deep drink");
        assertEquals(AvenueLogic.DeepDrinkDecision.IN_DEBT,
                AvenueLogic.deepDrinkDecision(true, false, true, true, false, true));
        assertEquals(AvenueLogic.DeepDrinkDecision.DISABLED,
                AvenueLogic.deepDrinkDecision(false, false, true, true, false, false));
    }

    @Test
    void featsCompleteAtThreshold() {
        assertFalse(AvenueLogic.featComplete(2999, 3000));
        assertTrue(AvenueLogic.featComplete(3000, 3000));
        assertTrue(AvenueLogic.featComplete(3001, 3000));
        assertFalse(AvenueLogic.featComplete(10, 0), "a zero threshold never auto-completes");
        // Every form has exactly one feat, and every feat's form round-trips.
        assertEquals(MorphForm.values().length, AvenueLogic.FEATS.size());
        for (MorphForm form : MorphForm.values()) {
            assertEquals(form, AvenueLogic.featFor(form).form());
            assertEquals(AvenueLogic.featFor(form), AvenueLogic.featByKey(AvenueLogic.featFor(form).key()));
        }
    }

    @Test
    void hundredBonesFeat() {
        // 1.4.22: the skeleton's feat — kill 100 skeletons, any race.
        AvenueLogic.FeatDef def = AvenueLogic.featFor(MorphForm.SKELETON);
        assertEquals("hundred-bones", def.key());
        assertEquals("The Hundred Bones", def.name());
        assertEquals("Kill 100 skeletons.", def.description());
        assertEquals(100, def.defaultThreshold());
        assertEquals(def, AvenueLogic.featByKey("hundred-bones"));
        assertFalse(AvenueLogic.featComplete(99, def.defaultThreshold()));
        assertTrue(AvenueLogic.featComplete(100, def.defaultThreshold()));
        assertTrue(AvenueLogic.featComplete(101, def.defaultThreshold()));
    }

    @Test
    void hundredBonesCountsBothBoneWalkers() {
        assertTrue(AvenueLogic.hundredBonesKill("SKELETON"));
        // The wither skeleton IS a skeleton (Tyler's ruling) — one
        // kill, one point, no bonus for the nastier brother.
        assertTrue(AvenueLogic.hundredBonesKill("WITHER_SKELETON"));
        assertTrue(AvenueLogic.hundredBonesKill("skeleton"), "the read forgives case");
        assertFalse(AvenueLogic.hundredBonesKill("ZOMBIE"));
        assertFalse(AvenueLogic.hundredBonesKill("SKELETON_HORSE"), "the horse is nobody's bones to count");
        assertFalse(AvenueLogic.hundredBonesKill("STRAY"), "a stray is a frozen cousin, not a skeleton");
        assertFalse(AvenueLogic.hundredBonesKill(null));
    }

    @Test
    void relicTableAndRoll() {
        AvenueLogic.RelicDrop drop = AvenueLogic.relicDropFor("WARDEN",
                List.of(new AvenueLogic.RelicDrop("WARDEN", MorphForm.IRON_GOLEM, 0.10)));
        assertEquals(MorphForm.IRON_GOLEM, drop.form());
        assertNull(AvenueLogic.relicDropFor("CREEPER", AvenueLogic.DEFAULT_DROPS),
                "creepers carry no relic by default");
        assertEquals(MorphForm.BAT, AvenueLogic.relicDropFor("bat", AvenueLogic.DEFAULT_DROPS).form(),
                "the default table: each creature drops its own relic");
        assertTrue(AvenueLogic.relicDrops(0.009, 0.01));
        assertFalse(AvenueLogic.relicDrops(0.011, 0.01));
        assertFalse(AvenueLogic.relicDrops(0.0, 0.0), "a zero chance never drops");
    }
}
