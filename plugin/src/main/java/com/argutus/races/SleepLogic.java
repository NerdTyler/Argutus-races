package com.argutus.races;

import java.util.Set;

/**
 * SLEEP RULES (1.4.18, Tyler's rulings 2026-12-03): the peoples of the
 * dark may rest in the Nether, and vampires sleep by day. Pure
 * decisions, no Bukkit types — everything here unit-tests headless;
 * the event glue lives in RaceListener.
 *
 * The laws:
 *  - NETHER BEDS: a player whose base race is in the configured
 *    nether-sleep list (default DEMON, TIEFLING), or who carries the
 *    Vampire subrace, may use a bed in the Nether — it works (rest +
 *    respawn point) instead of exploding. Everyone else keeps the
 *    vanilla explosion. The End is out of scope: vanilla everywhere.
 *  - VAMPIRE WINDOW: a vampire (the subrace, any base race — and, by
 *    the same axis, a stage-3 relapse whose sleep rules re-attached)
 *    may sleep ONLY while the overworld sun is up. The gate reads the
 *    OVERWORLD clock in every dimension: a vampire's Nether bed is
 *    gated by a sun they cannot see. At night the bed refuses them.
 *    This REPLACES the pre-1.4.18 blanket ban ("Vampires do not
 *    sleep"), which survives only as the vampire-day-sleep=off state.
 *  - DUSK WAKE: a completed vampire day-sleep advances the overworld
 *    to dusk (config sleep.dusk-time) — vampires sleep through the
 *    burning hours. The advance rides vanilla's own sleep machinery
 *    (see RaceListener's TimeSkipEvent handling and SPEC 1.4.18), so
 *    the players-sleeping-percentage rule is vanilla's own.
 *  - Non-vampire Demon/Tiefling sleep: vanilla rules in the overworld
 *    (night only); in the Nether no day/night gate applies to them —
 *    their beds simply work, and their rest never moves any clock.
 */
public final class SleepLogic {

    private SleepLogic() {}

    /** Vanilla's deep-sleep threshold: ticks in bed before a sleep counts as completed. */
    public static final long DEEP_SLEEP_TICKS = 100L;

    /** The dimensions the sleep laws speak about (mirrors World.Environment). */
    public enum Env { NORMAL, NETHER, THE_END, OTHER }

    /** What should happen when a player tries to enter a bed. */
    public enum Decision {
        /** Hands off: vanilla decides (and vanilla's answer stands). */
        VANILLA,
        /** A vampire outside their window (or with the window switched off): refuse. */
        REFUSE_VAMPIRE,
        /** A vampire inside their window: force the sleep; completion runs to dusk. */
        FORCE_VAMPIRE_DAY_SLEEP,
        /** A Nether-eligible non-vampire: force the sleep; a rest, no clock moves. */
        FORCE_NETHER_REST,
        /** A werewolf on a full-moon night: refused — the moon holds them (1.4.23). */
        REFUSE_WEREWOLF_FULL_MOON
    }

    /** What should happen when vanilla's sleep machinery is about to skip time. */
    public enum SkipDecision {
        /** Not ours: let the skip happen exactly as vanilla computed it. */
        LEAVE,
        /** Overworld skip caused by a vampire day-sleep: land at dusk instead of dawn. */
        REDIRECT_TO_DUSK,
        /** Nether skip caused by managed sleepers: cancel it, clocks untouched. */
        CANCEL_ONLY,
        /** Nether skip caused by a vampire day-sleep: cancel it here, advance the OVERWORLD to dusk. */
        CANCEL_AND_ADVANCE_DUSK
    }

    /**
     * Day, by the plugin's own night window (vampire.night-start /
     * night-end — the same bounds the night package reads): day is
     * simply "not night". Accepts a raw time-of-day or a full time;
     * the value is folded into one day either way.
     */
    public static boolean isDay(long time, long nightStart, long nightEnd) {
        long t = Math.floorMod(time, 24000L);
        return !(t >= nightStart && t <= nightEnd);
    }

    /** Nether-bed eligibility: the subrace always qualifies; a base race qualifies if listed. */
    public static boolean netherEligible(boolean vampire, Race race, Set<Race> netherRaces) {
        return vampire || (race != null && netherRaces != null && netherRaces.contains(race));
    }

    /**
     * The bed decision. {@code overworldDay} is ALWAYS read off the
     * overworld clock, whatever dimension the bed stands in (Tyler's
     * approved default) — the caller resolves it.
     */
    public static Decision decideBed(boolean netherEnabled, boolean vampireDaySleep,
                                     boolean vampire, Race race, Set<Race> netherRaces,
                                     Env env, boolean overworldDay) {
        if (env == Env.NETHER) {
            if (!netherEnabled || !netherEligible(vampire, race, netherRaces)) {
                return Decision.VANILLA; // the explosion stands
            }
            if (vampire) {
                if (!vampireDaySleep) return Decision.REFUSE_VAMPIRE;
                return overworldDay ? Decision.FORCE_VAMPIRE_DAY_SLEEP : Decision.REFUSE_VAMPIRE;
            }
            return Decision.FORCE_NETHER_REST;
        }
        if (env == Env.NORMAL) {
            if (!vampire) return Decision.VANILLA;
            if (!vampireDaySleep) return Decision.REFUSE_VAMPIRE;
            return overworldDay ? Decision.FORCE_VAMPIRE_DAY_SLEEP : Decision.REFUSE_VAMPIRE;
        }
        return Decision.VANILLA; // THE_END / OTHER: vanilla behavior everywhere else
    }

    /**
     * The bed decision with the werewolf's full-moon law (1.4.23): a
     * werewolf on a full-moon night is refused in a sky world — the
     * moon holds them in the wolf's shape and they do not sleep that
     * night. Every other night (and every no-sky world, where
     * {@code werewolfFullMoonNight} is always false) the decision is
     * exactly the vampire-era one. The caller computes the full-moon
     * flag through WerewolfLogic.sleepRefused on the bed's own world.
     */
    public static Decision decideBed(boolean netherEnabled, boolean vampireDaySleep,
                                     boolean vampire, Race race, Set<Race> netherRaces,
                                     Env env, boolean overworldDay,
                                     boolean werewolfFullMoonNight) {
        if (werewolfFullMoonNight && env == Env.NORMAL) return Decision.REFUSE_WEREWOLF_FULL_MOON;
        return decideBed(netherEnabled, vampireDaySleep, vampire, race, netherRaces, env, overworldDay);
    }

    /**
     * The skip decision, made when vanilla's sleep machinery fires its
     * TimeSkipEvent in some world. The deep-sleeper flags say WHOSE
     * completed sleep caused this world's skip (managed sleepers in
     * that world, at vanilla's deep-sleep threshold); vanilla itself
     * already enforced the players-sleeping-percentage before firing.
     */
    public static SkipDecision decideSkip(boolean nightSkip, Env env,
                                          boolean vampireDaySleeperDeep, boolean restSleeperDeep,
                                          boolean overworldDay) {
        if (!nightSkip) return SkipDecision.LEAVE;
        return switch (env) {
            case NORMAL -> (vampireDaySleeperDeep && overworldDay)
                    ? SkipDecision.REDIRECT_TO_DUSK : SkipDecision.LEAVE;
            case NETHER -> {
                if (vampireDaySleeperDeep) {
                    yield overworldDay ? SkipDecision.CANCEL_AND_ADVANCE_DUSK : SkipDecision.CANCEL_ONLY;
                }
                yield restSleeperDeep ? SkipDecision.CANCEL_ONLY : SkipDecision.LEAVE;
            }
            default -> SkipDecision.LEAVE;
        };
    }

    /**
     * The full-time of the next dusk (time-of-day == duskTime) STRICTLY
     * after {@code fullTime}: a vampire already at dusk sleeps to the
     * next one, never to a zero-length skip.
     */
    public static long duskTarget(long fullTime, long duskTime) {
        long dayStart = Math.floorDiv(fullTime, 24000L) * 24000L;
        long target = dayStart + Math.floorMod(duskTime, 24000L);
        if (target <= fullTime) target += 24000L;
        return target;
    }

    /** The skip amount that lands a world at dusk from {@code fullTime}. */
    public static long duskSkipAmount(long fullTime, long duskTime) {
        return duskTarget(fullTime, duskTime) - fullTime;
    }
}
