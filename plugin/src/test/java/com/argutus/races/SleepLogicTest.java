package com.argutus.races;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * SLEEP RULES (1.4.18, Tyler's rulings 2026-12-03): the Nether-bed
 * eligibility table, the vampire day-only window (read off the
 * overworld clock in every dimension), the refusal paths, the skip
 * decisions that turn a completed day-sleep into a dusk landing, and
 * the dusk arithmetic. The Bukkit glue in RaceListener cannot run
 * headless; everything it computes is decided here and pinned by these.
 */
class SleepLogicTest {

    private static final long NIGHT_START = 13000L;
    private static final long NIGHT_END = 23000L;
    private static final Set<Race> DEFAULT_NETHER_RACES = EnumSet.of(Race.DEMON, Race.TIEFLING);

    private static SleepLogic.Decision bed(boolean vampire, Race race, SleepLogic.Env env, boolean day) {
        return SleepLogic.decideBed(true, true, vampire, race, DEFAULT_NETHER_RACES, env, day);
    }

    // ------------------------------------------------------------- the window

    @Test
    void dayIsNotNightByThePluginsOwnWindow() {
        assertTrue(SleepLogic.isDay(0L, NIGHT_START, NIGHT_END));       // dawn
        assertTrue(SleepLogic.isDay(6000L, NIGHT_START, NIGHT_END));    // noon
        assertTrue(SleepLogic.isDay(12999L, NIGHT_START, NIGHT_END));   // last tick of day
        assertFalse(SleepLogic.isDay(13000L, NIGHT_START, NIGHT_END));  // nightfall
        assertFalse(SleepLogic.isDay(18000L, NIGHT_START, NIGHT_END));  // midnight
        assertFalse(SleepLogic.isDay(23000L, NIGHT_START, NIGHT_END));  // window's last night tick
        assertTrue(SleepLogic.isDay(23001L, NIGHT_START, NIGHT_END));   // pre-dawn counts as day
        // A full time folds into its day before the window is read.
        assertTrue(SleepLogic.isDay(24000L + 1000L, NIGHT_START, NIGHT_END));
        assertFalse(SleepLogic.isDay(48000L + 18000L, NIGHT_START, NIGHT_END));
    }

    // ------------------------------------------------------- Nether eligibility

    @Test
    void netherEligibilityTable() {
        assertTrue(SleepLogic.netherEligible(true, Race.HUMAN, DEFAULT_NETHER_RACES));  // the subrace
        assertTrue(SleepLogic.netherEligible(true, null, DEFAULT_NETHER_RACES));
        assertTrue(SleepLogic.netherEligible(false, Race.DEMON, DEFAULT_NETHER_RACES));
        assertTrue(SleepLogic.netherEligible(false, Race.TIEFLING, DEFAULT_NETHER_RACES));
        assertFalse(SleepLogic.netherEligible(false, Race.ELF, DEFAULT_NETHER_RACES));
        assertFalse(SleepLogic.netherEligible(false, Race.HUMAN, DEFAULT_NETHER_RACES));
        assertFalse(SleepLogic.netherEligible(false, null, DEFAULT_NETHER_RACES));
        // A config-emptied list leaves only the subrace eligible.
        assertFalse(SleepLogic.netherEligible(false, Race.DEMON, Set.of()));
        assertTrue(SleepLogic.netherEligible(true, Race.DEMON, Set.of()));
    }

    // ------------------------------------------------------------ bed decisions

    @Test
    void netherBedsForThePeoplesOfTheDark() {
        // Demon / Tiefling: the bed simply works, at either hour — the
        // day/night gate is a vampire rule, never theirs.
        assertEquals(SleepLogic.Decision.FORCE_NETHER_REST, bed(false, Race.DEMON, SleepLogic.Env.NETHER, true));
        assertEquals(SleepLogic.Decision.FORCE_NETHER_REST, bed(false, Race.DEMON, SleepLogic.Env.NETHER, false));
        assertEquals(SleepLogic.Decision.FORCE_NETHER_REST, bed(false, Race.TIEFLING, SleepLogic.Env.NETHER, true));
        assertEquals(SleepLogic.Decision.FORCE_NETHER_REST, bed(false, Race.TIEFLING, SleepLogic.Env.NETHER, false));
        // A Demon-Vampire in the Nether is gated as a vampire, not as a demon.
        assertEquals(SleepLogic.Decision.FORCE_VAMPIRE_DAY_SLEEP, bed(true, Race.DEMON, SleepLogic.Env.NETHER, true));
        assertEquals(SleepLogic.Decision.REFUSE_VAMPIRE, bed(true, Race.DEMON, SleepLogic.Env.NETHER, false));
    }

    @Test
    void netherBedsExplodeForEveryoneElse() {
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, Race.ELF, SleepLogic.Env.NETHER, true));
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, Race.HUMAN, SleepLogic.Env.NETHER, false));
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, null, SleepLogic.Env.NETHER, true));
        // Master switch off: vanilla everywhere, even for the eligible.
        assertEquals(SleepLogic.Decision.VANILLA, SleepLogic.decideBed(
                false, true, false, Race.DEMON, DEFAULT_NETHER_RACES, SleepLogic.Env.NETHER, true));
        assertEquals(SleepLogic.Decision.VANILLA, SleepLogic.decideBed(
                false, true, true, Race.TREANT, DEFAULT_NETHER_RACES, SleepLogic.Env.NETHER, true));
        // Config-emptied race list: the demon's bed explodes again.
        assertEquals(SleepLogic.Decision.VANILLA, SleepLogic.decideBed(
                true, true, false, Race.DEMON, Set.of(), SleepLogic.Env.NETHER, true));
    }

    @Test
    void vampireWindowInTheNetherReadsTheOverworldSun() {
        // Same vampire, same Nether bed — only the unseen overworld clock differs.
        assertEquals(SleepLogic.Decision.FORCE_VAMPIRE_DAY_SLEEP, bed(true, Race.TREANT, SleepLogic.Env.NETHER, true));
        assertEquals(SleepLogic.Decision.REFUSE_VAMPIRE, bed(true, Race.TREANT, SleepLogic.Env.NETHER, false));
    }

    @Test
    void vampireWindowInTheOverworld() {
        assertEquals(SleepLogic.Decision.FORCE_VAMPIRE_DAY_SLEEP, bed(true, Race.ELF, SleepLogic.Env.NORMAL, true));
        assertEquals(SleepLogic.Decision.REFUSE_VAMPIRE, bed(true, Race.ELF, SleepLogic.Env.NORMAL, false));
        // Window switched off: the pre-1.4.18 law — refused at either hour.
        assertEquals(SleepLogic.Decision.REFUSE_VAMPIRE, SleepLogic.decideBed(
                true, false, true, Race.ELF, DEFAULT_NETHER_RACES, SleepLogic.Env.NORMAL, true));
        assertEquals(SleepLogic.Decision.REFUSE_VAMPIRE, SleepLogic.decideBed(
                true, false, true, Race.ELF, DEFAULT_NETHER_RACES, SleepLogic.Env.NORMAL, false));
        assertEquals(SleepLogic.Decision.REFUSE_VAMPIRE, SleepLogic.decideBed(
                true, false, true, Race.ELF, DEFAULT_NETHER_RACES, SleepLogic.Env.NETHER, true));
    }

    @Test
    void nonVampiresKeepVanillaSleepEverywhereElse() {
        // Overworld: night-only vanilla for everyone else, demons included.
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, Race.DEMON, SleepLogic.Env.NORMAL, true));
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, Race.DEMON, SleepLogic.Env.NORMAL, false));
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, Race.HUMAN, SleepLogic.Env.NORMAL, true));
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, null, SleepLogic.Env.NORMAL, false));
        // The End is out of scope: vanilla behavior for every race, vampires included.
        assertEquals(SleepLogic.Decision.VANILLA, bed(true, Race.TREANT, SleepLogic.Env.THE_END, true));
        assertEquals(SleepLogic.Decision.VANILLA, bed(false, Race.DEMON, SleepLogic.Env.THE_END, true));
        assertEquals(SleepLogic.Decision.VANILLA, bed(true, Race.TREANT, SleepLogic.Env.OTHER, true));
    }

    // ----------------------------------------------------------- skip decisions

    @Test
    void overworldSkipRedirectsOnlyForADaySleep() {
        assertEquals(SleepLogic.SkipDecision.REDIRECT_TO_DUSK,
                SleepLogic.decideSkip(true, SleepLogic.Env.NORMAL, true, false, true));
        // The same vampire still in bed after nightfall is just a sleeper
        // in an ordinary night skip: dawn stands.
        assertEquals(SleepLogic.SkipDecision.LEAVE,
                SleepLogic.decideSkip(true, SleepLogic.Env.NORMAL, true, false, false));
        // An ordinary night skip (no vampire in a bed) is never touched.
        assertEquals(SleepLogic.SkipDecision.LEAVE,
                SleepLogic.decideSkip(true, SleepLogic.Env.NORMAL, false, false, false));
        assertEquals(SleepLogic.SkipDecision.LEAVE,
                SleepLogic.decideSkip(true, SleepLogic.Env.NORMAL, false, true, true));
        // Not a sleep skip at all (a command, another plugin): hands off.
        assertEquals(SleepLogic.SkipDecision.LEAVE,
                SleepLogic.decideSkip(false, SleepLogic.Env.NORMAL, true, false, true));
    }

    @Test
    void netherSkipsAreCancelledAndAVampireThereMovesTheOverworld() {
        assertEquals(SleepLogic.SkipDecision.CANCEL_AND_ADVANCE_DUSK,
                SleepLogic.decideSkip(true, SleepLogic.Env.NETHER, true, false, true));
        // Night already fell while the vampire rested: no advance, but the
        // Nether's own pointless skip is still cancelled.
        assertEquals(SleepLogic.SkipDecision.CANCEL_ONLY,
                SleepLogic.decideSkip(true, SleepLogic.Env.NETHER, true, false, false));
        // A demon's rest completing must not wake them at 100 ticks nor
        // move any clock: the skip that would do it is cancelled.
        assertEquals(SleepLogic.SkipDecision.CANCEL_ONLY,
                SleepLogic.decideSkip(true, SleepLogic.Env.NETHER, false, true, true));
        assertEquals(SleepLogic.SkipDecision.CANCEL_ONLY,
                SleepLogic.decideSkip(true, SleepLogic.Env.NETHER, false, true, false));
        // No managed sleeper caused it: hands off.
        assertEquals(SleepLogic.SkipDecision.LEAVE,
                SleepLogic.decideSkip(true, SleepLogic.Env.NETHER, false, false, true));
        assertEquals(SleepLogic.SkipDecision.LEAVE,
                SleepLogic.decideSkip(true, SleepLogic.Env.THE_END, true, true, true));
    }

    // -------------------------------------------------------------- dusk math

    @Test
    void duskTargetIsTheNextNightfallStrictlyAhead() {
        assertEquals(13000L, SleepLogic.duskTarget(1000L, 13000L));    // morning -> same day's dusk
        assertEquals(13000L, SleepLogic.duskTarget(0L, 13000L));       // dawn -> dusk
        assertEquals(37000L, SleepLogic.duskTarget(13000L, 13000L));   // AT dusk -> the next one
        assertEquals(37000L, SleepLogic.duskTarget(23500L, 13000L));   // pre-dawn -> sleeps the whole day
        assertEquals(3L * 24000L + 13000L, SleepLogic.duskTarget(3L * 24000L + 100L, 13000L));
        assertEquals(12000L, SleepLogic.duskSkipAmount(1000L, 13000L));
        assertEquals(13500L, SleepLogic.duskSkipAmount(23500L, 13000L));
    }
}
