package com.argutus.races;

/**
 * Pure movement-speed cap math (SPEC "MOVEMENT-SPEED CAP", balance-audit
 * E8 design default). No Bukkit types: everything here unit-tests headless.
 *
 * The cap is a CEILING on the total movement-speed modifier RACES itself
 * applies through its attribute write (RaceManager.applyAttributes: the
 * race attribute plus any future Races-driven speed term summed into that
 * write). It binds ONLY that write. Terms composed by other systems —
 * the Factions homeland ADD_SCALAR and vanilla potion Speed (including
 * this plugin's own potion-effect Speed, which vanilla composes as a
 * potion modifier, not an attribute write) — compose outside it and are
 * NOT bound by it.
 */
public final class SpeedCap {

    private SpeedCap() {}

    /**
     * Clamp a Races-applied movement-speed modifier to the configured
     * ceiling. One-sided by design: it is a ceiling, not a band — negative
     * modifiers (the Dwarf's -0.08) pass through untouched, and a
     * non-positive configured cap means "no positive Races speed term".
     */
    public static double clampRacesSpeedModifier(double rawModifier, double cap) {
        double ceiling = Math.max(0.0, cap);
        return Math.min(rawModifier, ceiling);
    }
}
