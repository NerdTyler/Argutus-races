package com.argutus.races;

/**
 * Per-race character HEIGHT (1.4.16, Tyler's ruling 2026-12-03): the native
 * SCALE attribute base value for each race. Pure math, no Bukkit types —
 * everything here unit-tests headless; the Bukkit write itself lives in
 * RaceManager.applyAttributes.
 *
 * The approved table (Tyler, verbatim — do not retune):
 *   Halfling 0.75, Dwarf 0.85, Human 1.0, Vampire 1.0, Merfolk 1.0,
 *   Tiefling 1.0, Elf 1.05, Orc 1.1, Demon 1.1, Treant 1.1.
 * Aarakocra was not in the ruling and stays 1.0. Vampirism is a SUBRACE
 * overlay, not a base race, so it never resizes the host: the VAMPIRE row
 * covers only legacy base-VAMPIRE records and reads 1.0 there too.
 *
 * The values are the SCALE attribute's BASE value (never a modifier), so
 * nothing stacks and a player with no race resolves to exactly 1.0.
 * Config (the {@code heights:} section) may override per race; a missing,
 * non-positive or NaN config value falls back to this table, and a config
 * value of exactly 1.0 is a plain no-op at vanilla size.
 */
public final class RaceScale {

    private RaceScale() {}

    /** The scale of a player with no race — vanilla size, exactly. */
    public static final double NO_RACE_SCALE = 1.0;

    /** The approved default for a race (1.0 for a null race). */
    public static double defaultScale(Race race) {
        if (race == null) return NO_RACE_SCALE;
        return switch (race) {
            case HALFLING -> 0.75;
            case DWARF -> 0.85;
            case ELF -> 1.05;
            case ORC, DEMON, TREANT -> 1.1;
            default -> 1.0; // HUMAN, VAMPIRE, MERFOLK, TIEFLING, AARAKOCRA
        };
    }

    /**
     * The scale to write for a player: a valid configured value wins,
     * anything else (missing key read as NaN, zero, negative, NaN) falls
     * back to the approved default. A null race always resolves to
     * {@link #NO_RACE_SCALE} — that is the race-removal reset.
     */
    public static double resolve(Race race, double configured) {
        if (race == null) return NO_RACE_SCALE;
        if (Double.isNaN(configured) || configured <= 0.0) return defaultScale(race);
        return configured;
    }
}
