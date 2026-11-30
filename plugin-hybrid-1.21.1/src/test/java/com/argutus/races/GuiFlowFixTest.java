package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GuiFlowFixTest {

    // ------------------------------------------ GUI-flow audit (1.4.10)
    //
    // The 2026-11-29 GUI-flow audit (~/workspace/gui-flow-parts/races.md)
    // found the GUI graph split in two — picker component and hub
    // component with no click path between them (L1) — plus six SMALL
    // navigation/honesty gaps (S1–S6; S7, no admin GUI, is an
    // observation recorded in the SPEC, not a defect). These pins hold
    // the graph edges and disclosures the fixes added, in the only
    // sense this Bukkit-free suite can: the pure slot/predicate/lore
    // rules the menus are built from.
    //
    // 1.4.11 (GUI-flow RE-AUDIT tail, Tyler's ruling (A) "fix the
    // tail, then ship"): the re-audit closed all eight findings above
    // and raised three NEW SMALLs against the fixed code — NEW-1 (a
    // same-sire re-offer self-declined by the stale prompt's close),
    // NEW-2 (the hub Cast lore still pointing at /race menu instead of
    // the door on the same screen), NEW-3 (the base grid's eleventh
    // seat aliasing the Vampire entry). Their pins live below, marked
    // with their finding ids.

    // ------------------------------------------------------------ L1
    //
    // The hallway: the picker carries a hub door in EVERY mode, and
    // the hub shows a picker door to a player with no base race.

    @Test
    void pickMenuHasHubDoorInEveryMode() {
        for (MenuManager.PickHolder.Mode mode : MenuManager.PickHolder.Mode.values()) {
            assertEquals("HUB", MenuManager.pickChromeAction(MenuManager.PICK_HUB_SLOT, mode),
                    "hub door missing in mode " + mode);
        }
    }

    @Test
    void pickChromeNeverSwallowsARaceButton() {
        // The picker's race buttons (the grid the audit walked: rows at
        // slots 10–16 and 20–22) and the Vampire entry (23) must never
        // resolve as chrome, in any mode — the hallway is added in the
        // bottom row, not over the choices.
        int[] raceSlots = {10, 11, 12, 13, 14, 15, 16, 20, 21, 22, 23};
        for (MenuManager.PickHolder.Mode mode : MenuManager.PickHolder.Mode.values()) {
            for (int slot : raceSlots) {
                assertNull(MenuManager.pickChromeAction(slot, mode),
                        "slot " + slot + " swallowed as chrome in mode " + mode);
            }
        }
        for (int slot : raceSlots) {
            assertNotEquals(slot, MenuManager.PICK_HUB_SLOT);
            assertNotEquals(slot, MenuManager.PICK_MODE_BACK_SLOT);
        }
    }

    @Test
    void hubShowsPickDoorExactlyToTheRaceless() {
        assertTrue(MenuManager.hubPickDoorShown(false));
        assertFalse(MenuManager.hubPickDoorShown(true));
    }

    // ------------------------------------------------------------ S3
    //
    // The Vampire-subrace picker's in-GUI return exists only there:
    // the plain picker and the owed base choice have no "normal list"
    // to return to, and their back slot stays inert.

    @Test
    void modeBackExistsOnlyInVampireSubraceMode() {
        assertEquals("BACK_TO_NORMAL", MenuManager.pickChromeAction(
                MenuManager.PICK_MODE_BACK_SLOT, MenuManager.PickHolder.Mode.VAMPIRE_SUBRACE));
        assertNull(MenuManager.pickChromeAction(
                MenuManager.PICK_MODE_BACK_SLOT, MenuManager.PickHolder.Mode.NORMAL));
        assertNull(MenuManager.pickChromeAction(
                MenuManager.PICK_MODE_BACK_SLOT, MenuManager.PickHolder.Mode.BASE_CHOICE));
    }

    // ------------------------------------------------------------ S1
    //
    // The settled-player early stop: the picker door reads the
    // manager's permanence predicate — the choice is open only while
    // there is no race yet, or the migration's base choice is owed.
    // A settled player (race, nothing owed) never sees the picker;
    // openPickMenu routes them to the hub with the refusal stated.

    @Test
    void settledGateIsThePermanencePredicate() {
        assertFalse(RaceManager.raceChoiceOpen(true, false));  // settled — picker refuses, hub instead
        assertTrue(RaceManager.raceChoiceOpen(false, false));  // unraced — picker opens
        assertTrue(RaceManager.raceChoiceOpen(true, true));    // owed base choice — picker opens
        assertTrue(RaceManager.raceChoiceOpen(false, true));   // owed, no base yet — picker opens
    }

    // ------------------------------------------------------------ S2
    //
    // The turn picker's BACK and price items are chrome: they live in
    // the bottom row (>= the 45-head page size, so they can never be
    // read as a target), clear of the prev/next/page slots the F-2
    // pager already owned, and inside the 54-slot inventory.

    @Test
    void turnPickChromeSlotsAreNeverTargets() {
        assertTrue(MenuManager.TURN_PICK_BACK_SLOT >= MenuManager.TURN_PICK_PAGE_SIZE);
        assertTrue(MenuManager.TURN_PICK_PRICE_SLOT >= MenuManager.TURN_PICK_PAGE_SIZE);
        assertTrue(MenuManager.TURN_PICK_BACK_SLOT < 54);
        assertTrue(MenuManager.TURN_PICK_PRICE_SLOT < 54);
        assertNotEquals(MenuManager.TURN_PICK_BACK_SLOT, MenuManager.TURN_PICK_PRICE_SLOT);
        assertNotEquals(45, MenuManager.TURN_PICK_BACK_SLOT);   // prev
        assertNotEquals(53, MenuManager.TURN_PICK_BACK_SLOT);   // next
        assertNotEquals(49, MenuManager.TURN_PICK_BACK_SLOT);   // page indicator
        assertNotEquals(45, MenuManager.TURN_PICK_PRICE_SLOT);
        assertNotEquals(53, MenuManager.TURN_PICK_PRICE_SLOT);
        assertNotEquals(49, MenuManager.TURN_PICK_PRICE_SLOT);
    }

    // ------------------------------------------------------------ S4
    //
    // The prompt states its numbers and the Esc rule; closing declines
    // only the offer the prompt presented.

    @Test
    void turningPromptStatesExpiryPeriodAndEscRule() {
        List<String> lore = MenuManager.turningPromptLore("Mina", 60L, 20L);
        assertTrue(lore.stream().anyMatch(l -> l.contains("60 seconds")),
                "expiry not stated: " + lore);
        assertTrue(lore.stream().anyMatch(l -> l.contains("20 minutes")),
                "turning period not quantified: " + lore);
        assertTrue(lore.stream().anyMatch(l -> l.contains("REFUSES")),
                "Esc rule not stated: " + lore);
        assertTrue(lore.get(0).startsWith("Mina offers"));
        // Numbers come from config at open time, never hard-coded:
        List<String> other = MenuManager.turningPromptLore(null, 90L, 45L);
        assertTrue(other.stream().anyMatch(l -> l.contains("90 seconds")));
        assertTrue(other.stream().anyMatch(l -> l.contains("45 minutes")));
        assertTrue(other.get(0).startsWith("A vampire offers"));
    }

    @Test
    void closeDeclinesOnlyThePresentedOffer() {
        UUID sire = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        assertTrue(MenuManager.turningCloseDeclines(sire, 7L, sire, 7L));
        assertFalse(MenuManager.turningCloseDeclines(other, 9L, sire, 7L)); // a newer offer stands — not ours to decline
        assertFalse(MenuManager.turningCloseDeclines(null, -1L, sire, 7L));  // already answered by click — no double count
    }

    // ------------------------------------------------- NEW-1 (1.4.11)
    //
    // The gap the S4 pin above left: a sire re-offering to the same
    // target inside the window. The fresh offer supersedes the one the
    // open prompt presented; when the stale prompt's close event fires
    // (the new prompt opens over it), the close must NOT decline the
    // fresh offer — same sire is not same offer. The close-decline is
    // keyed to the offer instance id.

    @Test
    void closeDoesNotDeclineASameSireReoffer() {
        UUID sire = UUID.randomUUID();
        // Standing: the fresh offer (id 8). Closing prompt: the stale
        // one, which presented id 7 — its close declines nothing.
        assertFalse(MenuManager.turningCloseDeclines(sire, 8L, sire, 7L));
        // The fresh prompt's own close DOES decline the fresh offer.
        assertTrue(MenuManager.turningCloseDeclines(sire, 8L, sire, 8L));
    }

    // ------------------------------------------------- NEW-2 (1.4.11)
    //
    // The hub Cast item's no-race lore names the Choose Your Race door
    // on the same screen (the L1 hallway) — not a command.

    @Test
    void castNoRaceLoreNamesTheDoorOnThisScreen() {
        List<String> lore = MenuManager.castNoRaceLore();
        assertTrue(lore.stream().anyMatch(l -> l.contains("Choose Your Race")),
                "the door on this screen is not named: " + lore);
        assertTrue(lore.stream().noneMatch(l -> l.contains("/race menu")),
                "still points at a command instead of the door: " + lore);
    }

    // ------------------------------------------------- NEW-3 (1.4.11)
    //
    // The base grid never aliases the Vampire entry: the old table's
    // eleventh seat WAS VAMPIRE_SLOT, dormant only because ten bases
    // are selectable today. An eleventh base would have rendered under
    // the Vampire entry and been shadowed by it in NORMAL mode.

    @Test
    void baseGridNeverAliasesTheVampireEntry() {
        Set<Integer> seen = new HashSet<>();
        for (int slot : MenuManager.SLOTS) {
            assertTrue(seen.add(slot), "duplicate base slot " + slot);
            assertNotEquals(MenuManager.VAMPIRE_SLOT, slot,
                    "base slot " + slot + " aliases the Vampire entry");
            assertNotEquals(MenuManager.PICK_HUB_SLOT, slot);
            assertNotEquals(MenuManager.PICK_MODE_BACK_SLOT, slot);
        }
        // Headroom: the grid seats more bases than are selectable
        // today, so the next base race lands on a real seat — and if
        // bases ever outgrow the grid, this pin fails loudly instead
        // of a player finding an unpickable race.
        assertTrue(MenuManager.SLOTS.length > Race.selectableBases().size(),
                "base grid has no headroom over the selectable bases");
    }

    // ------------------------------------------------- NEW-A (1.4.13)
    //
    // The cast refusal itself — the action bar tryCast's no-race
    // branch sends, reached from the hub Cast click, /race spell and
    // the sneak + right-click gesture alike — points the way the
    // shipped graph points: the Choose Your Race door on the race
    // hub, NEW-2's direction. The pre-L1 "/race menu" pointer NEW-2
    // removed from the hub Cast lore survived on the very refusal
    // that Cast click produces.

    @Test
    void castRefusalNamesTheHubDoorNotTheMenuCommand() {
        String refusal = SpellManager.noRaceCastRefusal();
        assertTrue(refusal.contains("Choose Your Race"),
                "the hub door is not named: " + refusal);
        assertTrue(refusal.contains("/race hub"),
                "the way to the screen the door lives on is not named: " + refusal);
        assertFalse(refusal.contains("/race menu"),
                "still teaches the pre-L1 text door: " + refusal);
    }

    // ------------------------------------------------- NEW-B (1.4.13)
    //
    // Ineligible hub doors refuse in place: the hub stays open and
    // the shared path's refusal fires — the behaviour Offer the
    // Turning (slot 23) already had. The Cast predicate is tryCast's
    // own refusal condition, the same state castNoRaceLore renders
    // in; the citizen-turn predicate is the sire gate slot 23's
    // picker stands behind, so cooldown refusals stay in place too.

    @Test
    void hubCastRefusesInPlaceExactlyWhenTryCastMustRefuse() {
        assertTrue(MenuManager.hubCastRefusesInPlace(false, false));   // no race, not vampire — refusal only
        assertFalse(MenuManager.hubCastRefusesInPlace(true, false));   // raced — the cast proceeds, hub closes
        assertFalse(MenuManager.hubCastRefusesInPlace(false, true));   // vampire, no base race — Summon Thrall proceeds
        assertFalse(MenuManager.hubCastRefusesInPlace(true, true));
    }

    @Test
    void hubCitizenTurnRefusesInPlaceExactlyBehindAClosedSireGate() {
        assertTrue(MenuManager.hubCitizenTurnRefusesInPlace(false));   // non-vampire or on cooldown — refusal only
        assertFalse(MenuManager.hubCitizenTurnRefusesInPlace(true));   // gate open — the offer path runs, hub closes
    }

    // ------------------------------------------------------------ S5

    @Test
    void readoutMarkAppendsWithoutMutating() {
        List<String> lore = new ArrayList<>(List.of("Base race: Elf"));
        List<String> marked = MenuManager.readout(lore);
        assertEquals(List.of("Base race: Elf", MenuManager.READOUT_MARK), marked);
        assertEquals(List.of("Base race: Elf"), lore);
    }

    // ------------------------------------------------------------ S6

    @Test
    void sirePriceLineNamesTheCost() {
        assertEquals("Costs you 4 hunger, paid when they accept.", MenuManager.sirePriceLine(4));
        assertTrue(MenuManager.sirePriceLine(7).contains("7 hunger"));
    }
}
