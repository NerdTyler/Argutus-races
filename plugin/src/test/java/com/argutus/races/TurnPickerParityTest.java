package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TurnPickerParityTest {

    // ------------------------------------------------- re-audit N1 (1.4.8)
    //
    // The 1.4.7 turn picker opened for anyone — the hub click ran no
    // sire check — and printed every other online player's base race,
    // Vampire-carrying and already-turning state as lore: a subset of
    // exactly the other-player data V4 had just admin-gated in
    // /race info and /race status. No turning could be effected (the
    // click-time gates held); the gap was gate symmetry + information.
    //
    // Both halves are pinned here: the picker now opens behind the
    // same sire gate as the offer itself (RaceManager.sireGateOpen —
    // the predicate RaceCommand.sireMayTurn reads, consulted at picker
    // open via guiMayOpenTurnPicker), and candidate lore carries state
    // lines only for a viewer allowed to read another player's state
    // (MenuManager.turnCandidateLore with showState = the V4 rule).

    @Test
    void sireGateTruthTable() {
        // A vampire off cooldown may offer — and may open the picker.
        assertTrue(RaceManager.sireGateOpen(true, false));
        // Not a vampire: no offer, no picker, whatever the cooldown.
        assertFalse(RaceManager.sireGateOpen(false, false));
        assertFalse(RaceManager.sireGateOpen(false, true));
        // A vampire whose blood is spent waits — picker included.
        assertFalse(RaceManager.sireGateOpen(true, true));
    }

    @Test
    void loreHidesStateFromNonAdminViewer() {
        // A plain sire browsing targets sees the name and the prompt —
        // never the candidate's race, Vampire flag, or turning flag,
        // whatever that state actually is. The prompt's wording changed
        // in 1.4.10 (GUI-flow audit S6): it no longer promises a bare
        // "Click to offer the turning" over heads whose hidden state may
        // make the offer impossible — it says the state is private and
        // the offer itself will say if it cannot land. The DISCLOSURE
        // rule this test pins is unchanged: no state lines, ever.
        assertEquals(List.of("Click to offer the turning — their state is",
                        "private; the offer will say if it cannot land."),
                MenuManager.turnCandidateLore("Elf", true, true, false));
        assertEquals(List.of("Click to offer the turning — their state is",
                        "private; the offer will say if it cannot land."),
                MenuManager.turnCandidateLore(null, false, false, false));
    }

    @Test
    void loreShowsStateToAdminViewer() {
        assertEquals(List.of("Base race: Elf", "Click to offer the turning."),
                MenuManager.turnCandidateLore("Elf", false, false, true));
        assertEquals(List.of("Base race: none yet — the turning needs a race underneath",
                        "Already carries the Vampire subrace.", "Already turning.",
                        "Click to offer the turning."),
                MenuManager.turnCandidateLore(null, true, true, true));
    }

    // ------------------------------------------------- full audit F-2 (1.4.9)
    //
    // The picker rendered into all 54 slots and broke at the 54th
    // candidate: no pagination, no pointer — candidates past 54 were
    // GUI-unreachable while /race turn <player> reached everyone.
    // It now pages at 45 heads with bottom-row navigation. The math
    // is pinned here: page counts, clamping, and the tiling property
    // (every index on exactly one page — the reachability rule).

    @Test
    void pageCountBoundaries() {
        assertEquals(1, MenuManager.turnPickerPageCount(0));
        assertEquals(1, MenuManager.turnPickerPageCount(1));
        assertEquals(1, MenuManager.turnPickerPageCount(45));
        assertEquals(2, MenuManager.turnPickerPageCount(46));
        // The old silent cap itself: 54 candidates were the most the
        // old picker could show; they now span two pages, all shown.
        assertEquals(2, MenuManager.turnPickerPageCount(54));
        assertEquals(2, MenuManager.turnPickerPageCount(55));
        assertEquals(3, MenuManager.turnPickerPageCount(120));
    }

    @Test
    void clampKeepsAnyPageInRange() {
        assertEquals(0, MenuManager.turnPickerClampPage(-3, 120));
        assertEquals(0, MenuManager.turnPickerClampPage(0, 120));
        assertEquals(2, MenuManager.turnPickerClampPage(2, 120));
        assertEquals(2, MenuManager.turnPickerClampPage(99, 120));
        assertEquals(0, MenuManager.turnPickerClampPage(5, 0));
        assertEquals(0, MenuManager.turnPickerClampPage(1, 45));
    }

    @Test
    void pageWindowsTileTheWholeList() {
        // Every candidate index falls in exactly one page window —
        // no one is skipped (the F-2 defect) and no one is doubled.
        int total = 120;
        boolean[] covered = new boolean[total];
        for (int page = 0; page < MenuManager.turnPickerPageCount(total); page++) {
            int start = MenuManager.turnPickerPageStart(page);
            int end = MenuManager.turnPickerPageEnd(page, total);
            assertTrue(end - start <= MenuManager.TURN_PICK_PAGE_SIZE);
            for (int i = start; i < end; i++) {
                assertFalse(covered[i], "index " + i + " on two pages");
                covered[i] = true;
            }
        }
        for (int i = 0; i < total; i++) assertTrue(covered[i], "index " + i + " on no page");
    }

    @Test
    void holderCarriesThePage() {
        var paged = new MenuManager.TurnPickHolder(List.of(), 2);
        assertEquals(2, paged.page());
        var first = new MenuManager.TurnPickHolder(List.of());
        assertEquals(0, first.page());
    }
}
