package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * THRALL FACTION GUARD predicate (Tyler, 2026-11-28: "Make the thralls not
 * attack faction members"). The guard protects a player only when the
 * thrall owner's faction id is present and equals the other player's
 * faction id — every null combination must read NOT mates, so a
 * factionless vampire's thrall keeps exactly the old owner-only rules.
 */
class FactionLogicTest {

    private static final UUID FACTION_A = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID FACTION_B = UUID.fromString("22222222-2222-2222-2222-222222222222");

    @Test
    void sameFactionIdIsAMatch() {
        assertTrue(FactionLogic.sameFaction(FACTION_A, FACTION_A));
        // A distinct UUID instance with the same value still matches.
        assertTrue(FactionLogic.sameFaction(FACTION_A, UUID.fromString(FACTION_A.toString())));
    }

    @Test
    void differentFactionsAreNotMates() {
        assertFalse(FactionLogic.sameFaction(FACTION_A, FACTION_B));
        assertFalse(FactionLogic.sameFaction(FACTION_B, FACTION_A));
    }

    @Test
    void factionlessOwnerHasNoMates() {
        assertFalse(FactionLogic.sameFaction(null, FACTION_A));
        assertFalse(FactionLogic.sameFaction(null, null));
    }

    @Test
    void factionlessOtherIsNeverAMate() {
        assertFalse(FactionLogic.sameFaction(FACTION_A, null));
    }
}
