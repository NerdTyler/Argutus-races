package com.argutus.races;

import java.util.UUID;

/**
 * Pure faction-membership logic behind the thrall friendly-fire guard
 * (Tyler, 2026-11-28: "Make the thralls not attack faction members").
 * Kept Bukkit-free so the predicate is unit-testable; the reflective
 * FactionsHook supplies the live faction ids at event time.
 */
public final class FactionLogic {

    private FactionLogic() {
    }

    /**
     * Two players are faction mates only when the owner's faction id is
     * present and the other player's faction id equals it. A factionless
     * owner has no mates (owner-only protection applies), and a factionless
     * other player is never a mate.
     */
    public static boolean sameFaction(UUID ownerFactionId, UUID otherFactionId) {
        return ownerFactionId != null && ownerFactionId.equals(otherFactionId);
    }
}
