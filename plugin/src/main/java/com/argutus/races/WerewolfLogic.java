package com.argutus.races;

import java.util.Locale;
import java.util.Set;

/**
 * Pure werewolf math (SPEC "Subraces — the Werewolf overlay", Tyler
 * 2026-12-08, Races 1.4.23). No Bukkit types: everything here unit-tests
 * headless, in the SubraceLogic pattern. The werewolf is the SECOND
 * content of the one subrace slot — mutually exclusive with VAMPIRE by
 * construction (one slot, see SubraceLogic.grantCheck).
 *
 * The load-bearing rules, decided here once:
 *  - MOON: a world's moon phase is (fullTime / 24000) % 8; phase 0 is
 *    the FULL MOON. Night is the vampire night window (13000-23000).
 *  - FORCED FORM: on a full-moon night, in a world WITH a sky (the
 *    overworld shape — NORMAL environment), the werewolf is forced
 *    into wolf form. Worlds without a sky/moon (Nether, End) NEVER
 *    force the shape — there is no moon there to answer to.
 *  - DAWN: the forced flag clears when the night ends; the FORM
 *    REMAINS until the player unmorphs voluntarily (the flag clears,
 *    the shape does not auto-shed — Tyler's build brief, decided in
 *    BUILD-NOTES 1.4.23).
 *  - SLEEP: refused only on full-moon nights (the forced nights);
 *    every other night a werewolf sleeps normally.
 *  - HOSTILE READ: the wolf shape is NOT hostile-read by default;
 *    guards read it as hostile ONLY while the full-moon forced state
 *    holds.
 *  - DIET: meat restores full hunger; non-meat restores a fraction
 *    (config werewolf.food-nonmeat-effectiveness, default 0.5 — the
 *    vampire's normal-food rule mirrored).
 *  - NIGHT HUNGER: hunger drains FASTER at night by a config fraction
 *    (werewolf.night-hunger-drain-extra-fraction, default 0.5 = +50%).
 *    The Nether reads as night for the whole package, drain included.
 *  - ACCIDENTAL SPREAD: a werewolf IN WOLF FORM dealing MELEE damage
 *    to a player accrues infection risk with the vampire Door-3 shape
 *    (base chance x (1 + step x prior hits in the rolling window)),
 *    under the werewolf config namespace.
 */
public final class WerewolfLogic {

    private WerewolfLogic() {}

    /** World shapes for the moon law: only WITH_SKY worlds have a moon. */
    public enum Sky { WITH_SKY, NO_SKY }

    public static Sky skyOf(String environmentName) {
        return "NORMAL".equals(norm(environmentName)) ? Sky.WITH_SKY : Sky.NO_SKY;
    }

    private static String norm(String s) {
        return s == null ? null : s.trim().toUpperCase(Locale.ROOT);
    }

    // ------------------------------------------------------------ the moon

    /** The moon phase (0-7) of a world's full time; phase 0 is the full moon. */
    public static int moonPhase(long fullTime) {
        long day = Math.floorDiv(fullTime, 24000L);
        return (int) Math.floorMod(day, 8L);
    }

    public static boolean isFullMoon(long fullTime) {
        return moonPhase(fullTime) == 0;
    }

    /** The night window, in time-of-day ticks (the vampire window: 13000-23000). */
    public static boolean isNight(long timeOfDay, long nightStart, long nightEnd) {
        long t = Math.floorMod(timeOfDay, 24000L);
        long start = Math.floorMod(nightStart, 24000L);
        long end = Math.floorMod(nightEnd, 24000L);
        if (start <= end) return t >= start && t <= end;
        return t >= start || t <= end;
    }

    public static boolean isNight(long timeOfDay) {
        return isNight(timeOfDay, 13000L, 23000L);
    }

    /** A full-moon NIGHT: full moon phase AND inside the night window, in a sky world. */
    public static boolean fullMoonNight(Sky sky, long fullTime, long nightStart, long nightEnd) {
        return sky == Sky.WITH_SKY && isFullMoon(fullTime)
                && isNight(fullTime, nightStart, nightEnd);
    }

    public static boolean fullMoonNight(Sky sky, long fullTime) {
        return fullMoonNight(sky, fullTime, 13000L, 23000L);
    }

    // ------------------------------------------------------- forced form

    /**
     * THE FORCED TRANSFORMATION: at dusk on a full-moon night the
     * werewolf is forced into wolf form and stays forced until dawn.
     * No-sky worlds (Nether/End) never force — decided here, unit-tested.
     */
    public static boolean forced(Sky sky, long fullTime, long nightStart, long nightEnd) {
        return fullMoonNight(sky, fullTime, nightStart, nightEnd);
    }

    public static boolean forced(Sky sky, long fullTime) {
        return forced(sky, fullTime, 13000L, 23000L);
    }

    /** An unmorph attempt while forced is refused; any other unmorph is free. */
    public static boolean unmorphRefused(boolean forcedState) {
        return forcedState;
    }

    /**
     * DAWN RELEASE (decided, BUILD-NOTES 1.4.23): when the forced state
     * ends, the forced FLAG clears but the form REMAINS — the player
     * sheds it voluntarily when they choose. This function is the
     * release decision: true when a standing forced state should clear.
     */
    public static boolean dawnReleases(boolean forcedState, Sky sky, long fullTime,
                                       long nightStart, long nightEnd) {
        return forcedState && !forced(sky, fullTime, nightStart, nightEnd);
    }

    /** Sleep is refused exactly on the forced nights (full-moon nights); never otherwise. */
    public static boolean sleepRefused(boolean werewolf, Sky sky, long fullTime,
                                       long nightStart, long nightEnd) {
        return werewolf && forced(sky, fullTime, nightStart, nightEnd);
    }

    public static boolean sleepRefused(boolean werewolf, Sky sky, long fullTime) {
        return sleepRefused(werewolf, sky, fullTime, 13000L, 23000L);
    }

    /** The guard read: the wolf reads hostile ONLY while the forced state holds. */
    public static boolean wolfReadsHostile(boolean forcedState) {
        return forcedState;
    }

    // ------------------------------------------------------------ the diet

    /** Vanilla meat foods (Material names) — the werewolf's true diet. */
    private static final Set<String> MEATS = Set.of(
            "BEEF", "COOKED_BEEF", "PORKCHOP", "COOKED_PORKCHOP",
            "MUTTON", "COOKED_MUTTON", "CHICKEN", "COOKED_CHICKEN",
            "RABBIT", "COOKED_RABBIT", "RABBIT_STEW",
            "COD", "COOKED_COD", "SALMON", "COOKED_SALMON",
            "TROPICAL_FISH", "PUFFERFISH", "ROTTEN_FLESH");

    public static boolean isMeat(String materialName) {
        String m = norm(materialName);
        return m != null && MEATS.contains(m);
    }

    /** Hunger effectiveness of a food for a werewolf: meat 1.0, anything else the configured fraction. */
    public static double foodEffectiveness(String materialName, double nonMeatEffectiveness) {
        if (isMeat(materialName)) return 1.0;
        double f = Double.isNaN(nonMeatEffectiveness) ? 0.5
                : Math.max(0.0, Math.min(1.0, nonMeatEffectiveness));
        return f;
    }

    // ------------------------------------------------------- night hunger

    /**
     * The hunger-drain multiplier for a werewolf: at night (the Nether
     * included — the package reads always-on there) the drain is
     * (1 + extraFraction); by day it is the plain 1.0.
     */
    public static double nightDrainMultiplier(boolean nightOrNether, double extraFraction) {
        if (!nightOrNether) return 1.0;
        double extra = Double.isNaN(extraFraction) ? 0.0 : Math.max(0.0, extraFraction);
        return 1.0 + extra;
    }

    /** The night package is live at night, and always in the Nether (the vampire Nether rule, mirrored). */
    public static boolean nightPackageActive(boolean night, boolean nether) {
        return night || nether;
    }

    // ------------------------------------------------- accidental spread

    /**
     * ACCIDENTAL SPREAD (werewolf Door 3): the trigger is narrow — the
     * attacker carries WEREWOLF, is IN WOLF FORM, and lands a MELEE hit
     * on a PLAYER victim. Nothing else accrues risk: no aura, no
     * contact, no human-form scratch, no projectile.
     */
    public static boolean infectionAccrues(boolean attackerWerewolf, boolean attackerInWolfForm,
                                           boolean melee, boolean victimIsPlayer) {
        return attackerWerewolf && attackerInWolfForm && melee && victimIsPlayer;
    }

    /** The Door-3 chance shape, mirrored: base x (1 + step x prior hits in window), clamped to [0,1]. */
    public static double infectionChance(double baseChance, int priorHitsInWindow, double accumulationStep) {
        return SubraceLogic.accidentalChance(baseChance, priorHitsInWindow, accumulationStep);
    }

    /**
     * The one infection-turn decision: no roll for the already-cursed
     * (either curse — mutual exclusion), the blessed, or the dead.
     * Consent is never consulted (Door 2 governs deliberate turning only).
     */
    public static boolean infectionTurnOccurs(double roll, double baseChance, int priorHitsInWindow,
                                               double accumulationStep, boolean blessed,
                                               boolean alreadyCursed, boolean survived) {
        if (blessed || alreadyCursed || !survived) return false;
        double r = Math.max(0.0, Math.min(1.0, roll));
        return r < infectionChance(baseChance, priorHitsInWindow, accumulationStep);
    }

    // ------------------------------------------------- homeland synergy

    /** Factions' full-strength werewolf hunger factor (HomelandSynergy.WEREWOLF_HUNGER_FACTOR, Factions 1.6.15). */
    public static final double HOMELAND_FULL_FACTOR = 0.5;

    /**
     * HOMELAND SYNERGY STRENGTH — the mirror of Factions'
     * HomelandSynergy.strengthFor (Factions 1.6.15), over plain names:
     * ETHNOSTATE: the state-race member reads 1.0, anyone else 0.0.
     * DOMINANT: the state-race member reads 0.5. MELTING_POT: any member
     * with a known race reads 0.5. Anything else (FOUNDING/MIXED/null)
     * reads 0.0. Race ids compare case-insensitively; a null member
     * race is always 0.0.
     */
    public static double homelandStrength(String compositionStatus, String stateRaceId,
                                          String memberEffectiveRaceId) {
        if (compositionStatus == null || memberEffectiveRaceId == null) return 0.0;
        String member = norm(memberEffectiveRaceId);
        String state = norm(stateRaceId);
        return switch (norm(compositionStatus)) {
            case "ETHNOSTATE" -> member.equals(state) ? 1.0 : 0.0;
            case "DOMINANT" -> member.equals(state) ? 0.5 : 0.0;
            case "MELTING_POT" -> 0.5;
            default -> 0.0;
        };
    }

    /**
     * The drawback factor at a synergy strength — the mirror of
     * Factions' HomelandSynergy.werewolfHungerFactor /
     * drawbackFactor(0.5, strength): 1.0 (no relief) at strength 0,
     * interpolating linearly to 0.5 (penalty halved) at strength 1.0;
     * at strength 0.5 the factor is exactly 0.75.
     */
    public static double werewolfHungerFactor(double strength) {
        double st = Double.isNaN(strength) ? 0.0 : Math.max(0.0, Math.min(1.0, strength));
        return 1.0 - st * (1.0 - HOMELAND_FULL_FACTOR);
    }

    /**
     * THE HOMELAND DECISION (1.4.23 cross-plugin seam): the factor that
     * scales the werewolf's night hunger-drain PENALTY (the extra
     * fraction). It is werewolfHungerFactor(strength) ONLY when the
     * member is werewolf-effective AND standing in their own faction's
     * claimed land AND the composition grants strength; otherwise 1.0
     * (the full penalty stands). In a werewolf ETHNOSTATE a
     * werewolf-effective member at home reads strength 1.0 -> factor
     * 0.5 (penalty halved); in a werewolf DOMINANT faction, strength
     * 0.5 -> factor 0.75.
     */
    public static double homelandPenaltyFactor(boolean werewolfEffective, boolean inOwnFactionLand,
                                               String compositionStatus, String stateRaceId,
                                               String memberEffectiveRaceId) {
        if (!werewolfEffective || !inOwnFactionLand) return 1.0;
        double strength = homelandStrength(compositionStatus, stateRaceId, memberEffectiveRaceId);
        if (strength <= 0.0) return 1.0;
        return werewolfHungerFactor(strength);
    }

    /**
     * The night drain multiplier with the homeland factor applied to
     * the PENALTY only: 1 + extra x homelandFactor. (The base 1.0 of
     * ordinary hunger is never homeland-scaled — only the curse's
     * extra night drain is, exactly as only the vampire's sunlight
     * drawback is scaled on its row.)
     */
    public static double nightDrainMultiplier(boolean nightOrNether, double extraFraction,
                                              double homelandPenaltyFactor) {
        if (!nightOrNether) return 1.0;
        double extra = Double.isNaN(extraFraction) ? 0.0 : Math.max(0.0, extraFraction);
        double f = Double.isNaN(homelandPenaltyFactor) ? 1.0
                : Math.max(0.0, Math.min(1.0, homelandPenaltyFactor));
        return 1.0 + extra * f;
    }

    // --------------------------------------------------------- pack howl

    /** PACK HOWL holds the signature slot while WEREWOLF is carried (winner-take-all, like Thrall). */
    public static boolean packHowlHoldsSlot(String subraceId) {
        return "WEREWOLF".equals(norm(subraceId));
    }

    /** One active pack at a time: a recast replaces the standing pack. */
    public static boolean recastReplacesPack(boolean packActive) {
        return packActive;
    }

    /** A pack wolf never targets its caster. */
    public static boolean packTargetAllowed(boolean targetIsCaster) {
        return !targetIsCaster;
    }
}
