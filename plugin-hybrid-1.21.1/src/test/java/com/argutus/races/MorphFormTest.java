package com.argutus.races;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THE MORPH TABLE (1.4.17, Tyler's rulings 2026-12-03): the race ->
 * shape mapping verbatim, vampire precedence over every base race,
 * and the shape properties the rulings pin (the bat fits a 1-block
 * hole; the Iron Golem scales UP; flight belongs to the five flying
 * shapes only; Blaze/Hoglin/Skeleton are the hostile reads).
 */
class MorphFormTest {

    @Test
    void approvedTableVerbatim() {
        assertEquals(MorphForm.HORSE, MorphForm.forIdentity(Race.HUMAN, false));
        assertEquals(MorphForm.ALLAY, MorphForm.forIdentity(Race.ELF, false));
        assertEquals(MorphForm.IRON_GOLEM, MorphForm.forIdentity(Race.DWARF, false));
        assertEquals(MorphForm.HOGLIN, MorphForm.forIdentity(Race.ORC, false));
        assertEquals(MorphForm.RABBIT, MorphForm.forIdentity(Race.HALFLING, false));
        assertEquals(MorphForm.GOAT, MorphForm.forIdentity(Race.TIEFLING, false));
        assertEquals(MorphForm.DOLPHIN, MorphForm.forIdentity(Race.MERFOLK, false));
        assertEquals(MorphForm.BLAZE, MorphForm.forIdentity(Race.DEMON, false));
        assertEquals(MorphForm.PARROT, MorphForm.forIdentity(Race.AARAKOCRA, false));
        assertEquals(MorphForm.BEE, MorphForm.forIdentity(Race.TREANT, false));
        assertEquals(MorphForm.BAT, MorphForm.forIdentity(Race.VAMPIRE, false));
    }

    @Test
    void dwarfIsTheGolemNotTheSilverfish() {
        // Tyler's correction: Iron Golem REPLACED Silverfish — one form.
        assertEquals("IRON_GOLEM", MorphForm.forIdentity(Race.DWARF, false).entityTypeName());
    }

    @Test
    void vampirePrecedenceOverEveryBaseRace() {
        // A vampire's shape is the Bat whatever stands underneath —
        // the Cursed Treant (TREANT + Vampire) is the canonical case.
        for (Race base : Race.values()) {
            assertEquals(MorphForm.BAT, MorphForm.forIdentity(base, true),
                    "vampire over " + base);
        }
        assertEquals(MorphForm.BAT, MorphForm.forIdentity(null, true));
    }

    @Test
    void noIdentityNoShape() {
        assertNull(MorphForm.forIdentity(null, false));
    }

    @Test
    void batFitsAOneBlockHole() {
        // Tyler's explicit ruling: at scale 0.5 the player stands
        // 1.8 * 0.5 = 0.9 blocks tall — through a 1-block gap.
        double batHeight = 1.8 * MorphForm.BAT.defaultScale();
        assertTrue(batHeight < 1.0, "bat height " + batHeight);
        assertTrue(MorphForm.BAT.defaultScale() <= 0.55);
    }

    @Test
    void ironGolemScalesUp() {
        // The one form bigger than its player: 2.7 blocks at 1.5, and
        // exiting restores the dwarf's own 0.85 (RaceScale's table).
        assertTrue(MorphForm.IRON_GOLEM.defaultScale() > 1.0);
        assertEquals(1.5, MorphForm.IRON_GOLEM.defaultScale(), 1e-9);
        assertEquals(0.85, RaceScale.defaultScale(Race.DWARF), 1e-9);
    }

    @Test
    void flightBelongsToTheFiveFlyingShapes() {
        assertTrue(MorphForm.BAT.flies());
        assertTrue(MorphForm.PARROT.flies());
        assertTrue(MorphForm.BLAZE.flies());
        assertTrue(MorphForm.BEE.flies());
        assertTrue(MorphForm.ALLAY.flies());
        assertFalse(MorphForm.DOLPHIN.flies());
        assertFalse(MorphForm.HORSE.flies());
        assertFalse(MorphForm.IRON_GOLEM.flies());
        assertFalse(MorphForm.HOGLIN.flies());
        assertFalse(MorphForm.GOAT.flies());
        assertFalse(MorphForm.RABBIT.flies());
        assertFalse(MorphForm.SKELETON.flies());
    }

    @Test
    void dolphinIsTheSwimmer() {
        assertTrue(MorphForm.DOLPHIN.swimmer());
        for (MorphForm f : MorphForm.values()) {
            if (f != MorphForm.DOLPHIN) assertFalse(f.swimmer(), f.name());
        }
    }

    @Test
    void hostileReadsAreBlazeHoglinAndSkeleton() {
        assertTrue(MorphForm.BLAZE.hostile());
        assertTrue(MorphForm.HOGLIN.hostile());
        // The Skeleton (1.4.22, Tyler's ruling): the world reads the
        // shape as a hostile presence, exactly as it reads a wild one.
        assertTrue(MorphForm.SKELETON.hostile());
        // The Iron Golem reads as a guardian, never a hostile presence.
        assertFalse(MorphForm.IRON_GOLEM.hostile());
        for (MorphForm f : MorphForm.values()) {
            if (f != MorphForm.BLAZE && f != MorphForm.HOGLIN && f != MorphForm.SKELETON) {
                assertFalse(f.hostile(), f.name());
            }
        }
    }

    @Test
    void skeletonIsTheFeatOnlyRow() {
        // 1.4.22: NO race is born to the skeleton — forIdentity and
        // baseForm never yield it, whatever the race, with or without
        // the vampire overlay. The shape is earned (The Hundred
        // Bones) or not held at all.
        for (Race race : Race.values()) {
            assertTrue(MorphForm.forIdentity(race, false) != MorphForm.SKELETON, race.name());
            assertTrue(MorphForm.forIdentity(race, true) != MorphForm.SKELETON, race.name());
            assertTrue(MorphForm.baseForm(race) != MorphForm.SKELETON, race.name());
        }
        assertEquals("Skeleton", MorphForm.SKELETON.displayName());
        assertEquals("SKELETON", MorphForm.SKELETON.entityTypeName());
        assertEquals(1.0, MorphForm.SKELETON.defaultScale(), 1e-9);
        // Tyler's ruling (2026-12-08): the wolf shape is a WEREWOLF — twice vanilla size.
        assertEquals(2.0, MorphForm.WOLF.defaultScale(), 1e-9);
        assertEquals(1.0, MorphForm.SKELETON.walkSpeedMultiplier(), 1e-9);
        assertEquals(0.10f, MorphForm.SKELETON.flySpeed(), 1e-9);
        // /morph skeleton resolves through the ordinary name path.
        assertEquals(MorphForm.SKELETON, MorphForm.fromName("skeleton"));
        assertEquals(MorphForm.SKELETON, MorphForm.fromName("SKELETON"));
    }

    @Test
    void everyFormHasAnOmenAndARealEntityName() {
        for (MorphForm f : MorphForm.values()) {
            assertFalse(f.omenLine().isBlank(), f.name());
            assertFalse(f.entityTypeName().isBlank(), f.name());
        }
    }

    @Test
    void combatProfilesAreTheCreaturesOwnNumbers() {
        // Tyler's combat ruling: form pool = the creature's vanilla HP,
        // attacks = the creature's own damage, signatures as ruled.
        assertEquals(6, MorphForm.BAT.formHealth());
        assertEquals(3, MorphForm.RABBIT.formHealth(), "the rabbit is three hearts of nothing");
        assertEquals(100, MorphForm.IRON_GOLEM.formHealth(), "the golem is a genuine tank");
        assertEquals(40, MorphForm.HOGLIN.formHealth());
        assertEquals(20, MorphForm.BLAZE.formHealth());
        assertEquals(15, MorphForm.IRON_GOLEM.attackDamage());
        assertEquals(6, MorphForm.HOGLIN.attackDamage());
        assertEquals(6, MorphForm.BLAZE.attackDamage());
        assertEquals(1, MorphForm.BAT.attackDamage(), "the bat's feeble bite — small forms are weak on purpose");
        assertEquals(MorphForm.MorphSignature.FIREBALL, MorphForm.BLAZE.signature());
        assertEquals(MorphForm.MorphSignature.STING, MorphForm.BEE.signature());
        assertEquals(MorphForm.MorphSignature.LAUNCH, MorphForm.IRON_GOLEM.signature());
        assertEquals(MorphForm.MorphSignature.KNOCKBACK, MorphForm.HOGLIN.signature());
        assertEquals(MorphForm.MorphSignature.RAM, MorphForm.DOLPHIN.signature());
        // The Skeleton (1.4.22): a wild one's own numbers — twenty
        // hearts of bone, a three-point blow, and the bow.
        assertEquals(20, MorphForm.SKELETON.formHealth());
        assertEquals(3, MorphForm.SKELETON.attackDamage());
        assertEquals(MorphForm.MorphSignature.BOWSHOT, MorphForm.SKELETON.signature());
    }

    @Test
    void baseFormIgnoresVampirism() {
        // Per-form model: a cursed treant's native forms are Bee AND Bat.
        assertEquals(MorphForm.BEE, MorphForm.baseForm(Race.TREANT));
        assertEquals(MorphForm.BAT, MorphForm.forIdentity(Race.TREANT, true));
        assertEquals(MorphForm.BEE, MorphForm.forIdentity(Race.TREANT, false));
    }
}
