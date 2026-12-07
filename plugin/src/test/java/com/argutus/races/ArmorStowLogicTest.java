package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ARMOR STOW (1.4.21): the morph armor decision table, proven with
 * string stand-ins (the registry-era APIs cannot construct an
 * ItemStack off a live server — the seam is generic precisely so the
 * whole table is testable). Slot order throughout is the record's:
 * helmet, chestplate, leggings, boots.
 */
class ArmorStowLogicTest {

    private static final List<String> FULL = List.of("helm", "chest", "legs", "boots");
    private static final List<String> BARE = Arrays.asList(null, null, null, null);

    // ------------------------------------------------------------- stow

    @Test
    void fullSetStowsWholeAndClearsEverySlot() {
        ArmorStowLogic.StowPlan<String> plan = ArmorStowLogic.planStow(FULL, null);
        assertEquals(FULL, plan.newStow());
        assertEquals(List.of(true, true, true, true), plan.clearWorn());
        assertTrue(plan.displaced().isEmpty());
    }

    @Test
    void partialSetStowsWhatIsWornAndLeavesGaps() {
        List<String> worn = Arrays.asList("helm", null, "legs", null);
        ArmorStowLogic.StowPlan<String> plan = ArmorStowLogic.planStow(worn, null);
        assertEquals(worn, plan.newStow());
        assertEquals(List.of(true, false, true, false), plan.clearWorn());
        assertTrue(plan.displaced().isEmpty());
    }

    @Test
    void emptySetStowsNothing() {
        ArmorStowLogic.StowPlan<String> plan = ArmorStowLogic.planStow(BARE, null);
        assertFalse(ArmorStowLogic.hasAny(plan.newStow()));
        assertEquals(List.of(false, false, false, false), plan.clearWorn());
        assertTrue(plan.displaced().isEmpty());
    }

    @Test
    void standingStowWinsItsSlotAndAWornTwinIsDisplacedNeverVoided() {
        // The abnormal merge (a stow already stands AND armor is
        // worn): the standing stow keeps its slot, the worn piece is
        // displaced to the inventory route — overwritten nowhere.
        List<String> standing = Arrays.asList("old-helm", null, null, null);
        List<String> worn = Arrays.asList("new-helm", "chest", null, null);
        ArmorStowLogic.StowPlan<String> plan = ArmorStowLogic.planStow(worn, standing);
        assertEquals(Arrays.asList("old-helm", "chest", null, null), plan.newStow());
        assertEquals(List.of("new-helm"), plan.displaced());
        assertEquals(List.of(true, true, false, false), plan.clearWorn());
    }

    @Test
    void formSwitchCarriesTheStowUntouched() {
        // The switch path: stow stands, slots are empty — the plan is
        // the identity, so the new morph's stow pass changes nothing.
        ArmorStowLogic.StowPlan<String> plan = ArmorStowLogic.planStow(BARE, FULL);
        assertEquals(FULL, plan.newStow());
        assertEquals(List.of(false, false, false, false), plan.clearWorn());
        assertTrue(plan.displaced().isEmpty());
    }

    // ------------------------------------------------------------- restore

    @Test
    void fullSetRoundTripsHome() {
        ArmorStowLogic.RestorePlan<String> plan =
                ArmorStowLogic.planRestore(FULL, BARE, Objects::equals);
        assertEquals(List.of(ArmorStowLogic.RestoreAction.PLACE, ArmorStowLogic.RestoreAction.PLACE,
                ArmorStowLogic.RestoreAction.PLACE, ArmorStowLogic.RestoreAction.PLACE), plan.actions());
        assertTrue(plan.overflow().isEmpty());
    }

    @Test
    void partialStowRestoresOnlyItsSlots() {
        List<String> stow = Arrays.asList(null, "chest", null, "boots");
        ArmorStowLogic.RestorePlan<String> plan =
                ArmorStowLogic.planRestore(stow, BARE, Objects::equals);
        assertEquals(List.of(ArmorStowLogic.RestoreAction.NONE, ArmorStowLogic.RestoreAction.PLACE,
                ArmorStowLogic.RestoreAction.NONE, ArmorStowLogic.RestoreAction.PLACE), plan.actions());
        assertTrue(plan.overflow().isEmpty());
    }

    @Test
    void restartRestorePathPlacesThePersistedStowOnABarePlayer() {
        // The restart/relog shape: the stow is read back out of the
        // record (a fresh list off disk) and the player wears nothing
        // — every piece lands home, nothing overflows, nothing doubles.
        List<String> persisted = ArmorStowLogic.fixed(Arrays.asList("helm", null, "legs", "boots"));
        ArmorStowLogic.RestorePlan<String> plan =
                ArmorStowLogic.planRestore(persisted, BARE, Objects::equals);
        assertEquals(ArmorStowLogic.RestoreAction.PLACE, plan.actions().get(0));
        assertEquals(ArmorStowLogic.RestoreAction.NONE, plan.actions().get(1));
        assertEquals(ArmorStowLogic.RestoreAction.PLACE, plan.actions().get(2));
        assertEquals(ArmorStowLogic.RestoreAction.PLACE, plan.actions().get(3));
        assertTrue(plan.overflow().isEmpty());
    }

    @Test
    void occupiedSlotDisplacesTheInterloperAndTheStowedPieceComesHome() {
        // Something was equipped meanwhile (an abnormal path — equip
        // is refused in form): the stowed piece takes its slot back,
        // and the interloper is what overflows to the inventory.
        List<String> wornNow = Arrays.asList("other-helm", null, null, null);
        ArmorStowLogic.RestorePlan<String> plan =
                ArmorStowLogic.planRestore(FULL, wornNow, Objects::equals);
        assertEquals(ArmorStowLogic.RestoreAction.DISPLACE, plan.actions().get(0));
        assertEquals(List.of("other-helm"), plan.overflow());
        assertEquals(ArmorStowLogic.RestoreAction.PLACE, plan.actions().get(1));
    }

    @Test
    void identicalPieceAlreadyHomeIsDiscardedNotDuplicated() {
        // The crash window: the platform's own save put the worn
        // piece back while the stow still stood. The stow copy must
        // be recognised as the same piece and dropped — placing or
        // overflowing it would duplicate the armor.
        ArmorStowLogic.RestorePlan<String> plan =
                ArmorStowLogic.planRestore(FULL, FULL, Objects::equals);
        assertTrue(plan.actions().stream()
                .allMatch(a -> a == ArmorStowLogic.RestoreAction.DISCARD));
        assertTrue(plan.overflow().isEmpty());
    }

    @Test
    void everyStowedPieceIsAccountedForExactlyOnce() {
        List<String> stow = Arrays.asList("helm", "chest", "legs", null);
        List<String> wornNow = Arrays.asList("helm", "other-chest", null, null);
        ArmorStowLogic.RestorePlan<String> plan =
                ArmorStowLogic.planRestore(stow, wornNow, Objects::equals);
        long accounted = plan.actions().stream()
                .filter(a -> a != ArmorStowLogic.RestoreAction.NONE).count();
        assertEquals(3, accounted, "placed + discarded + displaced = the stowed count");
        assertEquals(ArmorStowLogic.RestoreAction.DISCARD, plan.actions().get(0));
        assertEquals(ArmorStowLogic.RestoreAction.DISPLACE, plan.actions().get(1));
        assertEquals(ArmorStowLogic.RestoreAction.PLACE, plan.actions().get(2));
        assertEquals(List.of("other-chest"), plan.overflow(),
                "the overflow carries the displaced worn piece, never a stowed one");
    }

    // ------------------------------------------------------------- helpers

    @Test
    void fixedNormalisesAnyListToFourSlots() {
        assertEquals(BARE, ArmorStowLogic.fixed(null));
        assertEquals(Arrays.asList("a", null, null, null), ArmorStowLogic.fixed(List.of("a")));
        assertEquals(FULL, ArmorStowLogic.fixed(List.of("helm", "chest", "legs", "boots", "extra")));
        assertFalse(ArmorStowLogic.hasAny(null));
        assertFalse(ArmorStowLogic.hasAny(BARE));
        assertTrue(ArmorStowLogic.hasAny(FULL));
    }

    @Test
    void slotForTypeNameReadsTheArmorFamilies() {
        assertEquals(ArmorStowLogic.Slot.HELMET, ArmorStowLogic.slotForTypeName("DIAMOND_HELMET"));
        assertEquals(ArmorStowLogic.Slot.HELMET, ArmorStowLogic.slotForTypeName("TURTLE_HELMET"));
        assertEquals(ArmorStowLogic.Slot.HELMET, ArmorStowLogic.slotForTypeName("CARVED_PUMPKIN"));
        assertEquals(ArmorStowLogic.Slot.HELMET, ArmorStowLogic.slotForTypeName("WITHER_SKELETON_SKULL"));
        assertEquals(ArmorStowLogic.Slot.HELMET, ArmorStowLogic.slotForTypeName("ZOMBIE_HEAD"));
        assertEquals(ArmorStowLogic.Slot.CHESTPLATE, ArmorStowLogic.slotForTypeName("NETHERITE_CHESTPLATE"));
        assertEquals(ArmorStowLogic.Slot.CHESTPLATE, ArmorStowLogic.slotForTypeName("ELYTRA"));
        assertEquals(ArmorStowLogic.Slot.LEGGINGS, ArmorStowLogic.slotForTypeName("IRON_LEGGINGS"));
        assertEquals(ArmorStowLogic.Slot.BOOTS, ArmorStowLogic.slotForTypeName("GOLDEN_BOOTS"));
        assertNull(ArmorStowLogic.slotForTypeName("DIAMOND_SWORD"));
        assertNull(ArmorStowLogic.slotForTypeName("STICK"));
        assertNull(ArmorStowLogic.slotForTypeName(null));
    }
}
