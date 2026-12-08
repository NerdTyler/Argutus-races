package com.argutus.races;

import java.util.Locale;
import java.util.Set;

/**
 * Pure subrace math (SPEC "Subraces — the Vampire overlay" + the BESPOKE
 * VARIANTS sheets). No Bukkit types: everything here unit-tests headless.
 * Race/subrace ids are the uppercase enum names ("DWARF", "VAMPIRE").
 */
public final class SubraceLogic {

    private SubraceLogic() {}

    /**
     * The ONLY doors through which a subrace may be granted. There is
     * deliberately no PASSIVE / AURA / CONTACT value: vampirism never
     * spreads on its own (SPEC: no passive spread — a town "going vampire"
     * is always somebody's campaign, or — Door 3 — somebody's carelessness
     * at the feeding). ACCIDENTAL_FEEDING is NOT a passive door: it fires
     * only inside the deliberate blood-feeding act, on a per-feeding roll.
     * RITUAL (Door 4, Tyler 2026-11-28) is a deliberate SELF-turning by rite:
     * the seeker performs it on themselves, at night, unblessed, paying
     * offerings and a blood price — an act of will, never weather.
     * BESTOWAL (the Vampire Church rite, FAITH-SPEC §F14, Races 1.4.15) is a
     * deliberate turning officiated at a vampire-founded church's temple:
     * the officiant stands as sire and pays the sire's standing costs
     * through {@code RaceManager.bestowVampire} — again an act of will,
     * never weather.
     * The no-passive-spread invariant test asserts this enum never grows a
     * passive/aura/contact value.
     */
    public enum GrantSource { SELECTION, TURNING, MOD_HOOK, ADMIN, MIGRATION, ACCIDENTAL_FEEDING, RELAPSE, RITUAL, BESTOWAL }

    /** What load-time migration does with a legacy standalone-VAMPIRE record. */
    public enum MigrationAction { NONE, TYLER_CURSED_TREANT, PROMPT_BASE_CHOICE }

    /** A citizen's answer to a turning attempt (SPEC Door 2 disposition rules). */
    public enum Disposition { ACCEPT, REFUSE, FLEE, REPORT }

    /** Tyler's own UUID — his migration is settled law (TREANT + Vampire). */
    public static final String TYLER_UUID = "4494dd07-9a8b-491d-a73e-6e85f304a2a6";

    private static String norm(String id) {
        return id == null ? null : id.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * SUBRACE UNITY (Tyler 2026-11-27): EFFECTIVE RACE = the Vampire subrace
     * if carried, else the base race. This is the ONE function every
     * ethnostate-facing consumer reads (composition, homeland synergy,
     * migration acceptance, recruitment) — nobody reimplements it.
     */
    public static String effectiveRaceId(String baseRaceId, String subraceId) {
        String sub = norm(subraceId);
        if ("VAMPIRE".equals(sub)) return "VAMPIRE";
        if ("WEREWOLF".equals(sub)) return "WEREWOLF";
        return norm(baseRaceId);
    }

    // ------------------------------------------- mutual exclusion (1.4.23)

    /** What a subrace grant attempt finds standing in the one slot. */
    public enum GrantCheck { GRANT, ALREADY_CARRIES, OTHER_CURSE }

    /**
     * MUTUAL EXCLUSION (Tyler 2026-12-08): the subrace field holds ONE
     * value, so a second curse can never stack on the first. A grant of
     * the SAME curse a carrier already holds is ALREADY_CARRIES; a grant
     * of the OTHER curse is OTHER_CURSE — the attempt fails with a clear
     * message until the standing curse is cured (curing strips the slot
     * to the base race, and only then can the other curse take hold).
     * An empty slot grants freely. Null/invalid ids read as an empty slot
     * on the existing side and refuse nothing on the new side.
     */
    public static GrantCheck grantCheck(String existingSubraceId, String newSubraceId) {
        String existing = norm(existingSubraceId);
        String incoming = norm(newSubraceId);
        if (existing == null || incoming == null) return GrantCheck.GRANT;
        return existing.equals(incoming) ? GrantCheck.ALREADY_CARRIES : GrantCheck.OTHER_CURSE;
    }

    /** True when a carrier of {@code existingSubraceId} blocks a turning/grant of {@code newSubraceId}. */
    public static boolean otherCurseBlocks(String existingSubraceId, String newSubraceId) {
        return grantCheck(existingSubraceId, newSubraceId) == GrantCheck.OTHER_CURSE;
    }

    /**
     * The generalized bestowal decision (1.4.23): the vampire seam's
     * refusal table with the target curse as a parameter — refuses when
     * the recipient already carries the TARGET curse, carries the OTHER
     * curse (mutual exclusion), has no base race, has a turning in
     * progress, is blessed, or the sire cannot pay. The vampire
     * {@link #bestowalDecision} delegates here so both seams share one
     * decision and vampire behaviour is unchanged.
     */
    public static BestowalDecision bestowDecision(boolean alreadyTarget, boolean otherCurse,
                                                  boolean hasRace, boolean pendingTurning,
                                                  boolean blessed, boolean sireCanPay) {
        if (alreadyTarget) return BestowalDecision.ALREADY_VAMPIRE;
        if (otherCurse) return BestowalDecision.OTHER_CURSE;
        if (!hasRace) return BestowalDecision.NO_BASE_RACE;
        if (pendingTurning) return BestowalDecision.TURNING_IN_PROGRESS;
        if (blessed) return BestowalDecision.BLESSED;
        if (!sireCanPay) return BestowalDecision.SIRE_CANNOT_PAY;
        return BestowalDecision.GRANT;
    }

    /**
     * Bespoke variants are DESIGNED, not stacked (SPEC BESPOKE VARIANTS):
     * combinations whose parent mechanics directly contradict get their own
     * trait sheet. Returns the variant id or null for a standard overlay.
     */
    public static String bespokeVariant(String baseRaceId, String subraceId) {
        if (!"VAMPIRE".equals(norm(subraceId))) return null;
        String base = norm(baseRaceId);
        if ("TREANT".equals(base)) return "CURSED_TREANT";
        if ("DEMON".equals(base)) return "BLOOD_DEMON";
        return null;
    }

    public static String variantDisplayName(String variantId) {
        if (variantId == null) return null;
        return switch (variantId) {
            case "CURSED_TREANT" -> "Cursed Treant";
            case "BLOOD_DEMON" -> "Blood Demon";
            default -> null;
        };
    }

    public static boolean isBespoke(String baseRaceId, String subraceId) {
        return bespokeVariant(baseRaceId, subraceId) != null;
    }

    /**
     * The one signature-active slot: a carried subrace with its own signature
     * active overrides the base race's (the vampire wins the slot — Summon
     * Thrall). Curing lifts the subrace and the base active returns.
     */
    public static String signatureSpellName(String baseSpellName, String subraceId, String subraceSpellName) {
        if (norm(subraceId) != null && subraceSpellName != null) return subraceSpellName;
        return baseSpellName;
    }

    /** Display identity: bespoke variant name, else "Base-Subrace", else base. */
    public static String displayName(String baseDisplay, String subraceDisplay, String variantId) {
        String variant = variantDisplayName(variantId);
        if (variant != null) return variant;
        if (subraceDisplay != null && baseDisplay != null) return baseDisplay + "-" + subraceDisplay;
        return baseDisplay;
    }

    // ------------------------------------------------------------- turning

    /** When a consented turning takes hold: acceptance + the turning period. */
    public static long turningCompletesAt(long acceptedAtMillis, long periodMillis) {
        return acceptedAtMillis + Math.max(0L, periodMillis);
    }

    public static boolean turningComplete(long nowMillis, long completesAtMillis) {
        return nowMillis >= completesAtMillis;
    }

    /** The sire pays the turning cost from the package's existing hunger economy. */
    public static boolean sireCanPay(int foodLevel, int hungerCost) {
        return foodLevel > Math.max(0, hungerCost);
    }

    public static int foodAfterTurningCost(int foodLevel, int hungerCost) {
        return Math.max(0, foodLevel - Math.max(0, hungerCost));
    }

    // ------------------------------------- cursed treant: moonlight feeding

    /**
     * CURSED TREANT moonlight gate (its sheet): inverted photosynthesis
     * feeds ONLY under open night sky in the overworld — night, and sky
     * light at full (15), the treant's own sunlight number mirrored.
     * The engine's per-tick accumulation reuses the parent treant rate
     * (treant.photosynthesis-seconds-per-food, +1 hunger per 8s default).
     */
    public static boolean moonlightFeeds(boolean overworld, boolean night, int skyLight) {
        return overworld && night && skyLight >= 15;
    }

    // ------------------------------------------ vampire: sun exposure

    /**
     * SUN EXPOSURE — the vampire sheet's first gate, in Tyler's stated
     * shape (2026-12-05): "unless there is something over the vampire or
     * the vampire is wearing a hat, they will take sun damage." Exposure
     * is a GEOMETRY question — does anything in the vampire's column rise
     * above his feet? — decided here on block data (the column's highest
     * block vs the feet), NOT on the light engine's stored sky-light
     * value. The 1.4.19 post-mortem verified every other link of the sun
     * chain (engine tick, record load, overlay dispatch, config, damage
     * tail, the saved light data itself) and the burn still never landed
     * in live play: the runtime light read is the one input this code
     * cannot vouch for, so the law no longer depends on it. Exposed iff
     * overworld, day, and highestBlockY <= feetY (the ground a standing
     * vampire occupies is one below his feet; anything at or above his
     * head is overhead cover).
     */
    public static boolean sunExposed(boolean overworld, boolean day, int highestBlockY, int feetY) {
        return overworld && day && highestBlockY <= feetY;
    }

    /** A feeding tick is due once the accumulated seconds reach the rate. */
    public static boolean feedingTickDue(int accumulatedSeconds, int secondsPerFood) {
        return accumulatedSeconds >= Math.max(1, secondsPerFood);
    }

    // ------------------------------------- cursed treant: grave bloom

    /**
     * GRAVE BLOOM (Cursed Treant sheet): Verdant Presence INVERTED — fungi,
     * mushrooms and nether wart thrive in its radius; LIVING crops get NO
     * bonus. Material names are Bukkit Material enum names, passed as
     * strings so this stays headless-testable.
     */
    public static boolean graveBloomThrives(String materialName) {
        String m = norm(materialName);
        if (m == null) return false;
        return switch (m) {
            case "NETHER_WART", "BROWN_MUSHROOM", "RED_MUSHROOM",
                 "CRIMSON_FUNGUS", "WARPED_FUNGUS" -> true;
            default -> false;
        };
    }

    /** Of the Grave Bloom set, only nether wart is ageable and advances. */
    public static boolean graveBloomAdvances(String materialName) {
        return "NETHER_WART".equals(norm(materialName));
    }

    // --------------------------------------------------------- blood-ward

    /** BLOOD-WARD (Blood Demon sheet): a blood drink grants water tolerance. */
    public static long wardExpiry(long nowMillis, long wardMinutes) {
        return nowMillis + Math.max(0L, wardMinutes) * 60_000L;
    }

    public static boolean wardActive(long nowMillis, long expiryMillis) {
        return expiryMillis > 0 && nowMillis < expiryMillis;
    }

    /** Warn once as the ward runs out: active, but inside the warning window. */
    public static boolean wardWarnDue(long nowMillis, long expiryMillis, long warnMillis) {
        return wardActive(nowMillis, expiryMillis) && (expiryMillis - nowMillis) <= Math.max(0L, warnMillis);
    }

    // ------------------------------------------------------- citizen turning

    private static final Set<String> RECEPTIVE_TRAITS = Set.of("MORBID", "CURIOUS", "DEATHBOUND", "MACABRE");

    /**
     * Citizen disposition (SPEC Door 2): citizens of Undeath/Death-tenet
     * faiths and the morbid/curious accept readily. Everyone else answers by
     * roll: [0, refuseCutoff) REFUSE, [refuseCutoff, fleeCutoff) FLEE, else
     * REPORT — a reported attempt is an assault-class offense their faction
     * notices. Cutoffs are config fractions in [0,1].
     */
    public static Disposition citizenDisposition(boolean darkFaith, String trait, double roll,
                                                 double refuseCutoff, double fleeCutoff) {
        if (darkFaith) return Disposition.ACCEPT;
        if (trait != null && RECEPTIVE_TRAITS.contains(trait.trim().toUpperCase(Locale.ROOT))) {
            return Disposition.ACCEPT;
        }
        double r = Math.max(0.0, Math.min(1.0, roll));
        if (r < refuseCutoff) return Disposition.REFUSE;
        if (r < fleeCutoff) return Disposition.FLEE;
        return Disposition.REPORT;
    }

    // ------------------------------------------- door 3: the accident

    /**
     * DOOR 3 — ACCIDENTAL TRANSMISSION (Tyler 2026-11-27 21:13/21:14).
     * Effective chance for one feeding: base x (1 + step x prior feedings
     * the victim suffered inside the rolling window). DESIGN DEFAULTS:
     * base 0.02, step 0.5, window 7 days — all config, never hardcoded at
     * call sites. Players are exposed EXACTLY as citizens (Tyler flipped
     * the protective draft within the minute): there is deliberately no
     * player-protection / taint branch anywhere in this math.
     */
    public static double accidentalChance(double baseChance, int priorFeedingsInWindow,
                                          double accumulationStep) {
        double base = Math.max(0.0, Math.min(1.0, baseChance));
        int prior = Math.max(0, priorFeedingsInWindow);
        double step = Math.max(0.0, accumulationStep);
        return Math.max(0.0, Math.min(1.0, base * (1.0 + step * prior)));
    }

    /** Feedings suffered inside the rolling window (timestamps strictly after the cutoff). */
    public static int countFeedingsInWindow(java.util.List<Long> feedingTimes, long nowMillis,
                                            long windowMillis) {
        if (feedingTimes == null) return 0;
        long cutoff = nowMillis - Math.max(0L, windowMillis);
        int n = 0;
        for (Long ts : feedingTimes) {
            if (ts != null && ts > cutoff && ts <= nowMillis) n++;
        }
        return n;
    }

    /** SURVIVAL REQUIREMENT: a victim drained to death does NOT turn — the dead are just dead. */
    public static boolean victimSurvives(boolean dead, double healthAfterFeeding) {
        return !dead && healthAfterFeeding > 0.0;
    }

    /**
     * The one accidental-turn decision. The BLESSING gate comes first: a
     * victim holding a live Faith blessing (ArgutusFaith-owned state, read
     * through FaithHook) has transmission chance 0 — the blessing stops
     * the sickness, never the bite. Already-vampire victims and the dead
     * never roll. Consent is NOT consulted: consent governs Door 2 only.
     */
    public static boolean accidentalTurnOccurs(double roll, double baseChance,
                                               int priorFeedingsInWindow, double accumulationStep,
                                               boolean blessed, boolean alreadyVampire,
                                               boolean survived) {
        if (blessed || alreadyVampire || !survived) return false;
        double r = Math.max(0.0, Math.min(1.0, roll));
        return r < accidentalChance(baseChance, priorFeedingsInWindow, accumulationStep);
    }

    // ------------------------------------------- door 4: the self-rite

    /**
     * DOOR 4 — THE RITE OF THE FIRST NIGHT (Tyler 2026-11-28): a
     * non-vampire turns THEMSELVES by dark ritual. The eligibility
     * decision, in check order: the already-turned have nothing to seek;
     * a live Faith BLESSING stops the sickness taking root at all, so it
     * bars the rite exactly as it bars Door 3 (the blessing must lapse
     * first); the rite belongs to the night window; and the offerings
     * must be in hand. Nothing is consumed unless the result is ELIGIBLE.
     */
    public enum RitualEligibility { ELIGIBLE, ALREADY_VAMPIRE, BLESSED, NOT_NIGHT, MISSING_OFFERINGS }

    public static RitualEligibility ritualEligibility(boolean alreadyVampire, boolean blessed,
                                                      boolean night, boolean offeringsPresent) {
        if (alreadyVampire) return RitualEligibility.ALREADY_VAMPIRE;
        if (blessed) return RitualEligibility.BLESSED;
        if (!night) return RitualEligibility.NOT_NIGHT;
        if (!offeringsPresent) return RitualEligibility.MISSING_OFFERINGS;
        return RitualEligibility.ELIGIBLE;
    }

    /** The ritual night window over world time (default 13000-23000, the vanilla night). */
    public static boolean ritualNight(long worldTime, long nightStart, long nightEnd) {
        long start = Math.max(0L, nightStart);
        long end = Math.max(start, nightEnd);
        return worldTime >= start && worldTime <= end;
    }

    /** True when every required offering (material name -> count) is carried in at least the required count. */
    public static boolean offeringsPresent(java.util.Map<String, Integer> carried,
                                           java.util.Map<String, Integer> required) {
        if (required == null || required.isEmpty()) return true;
        if (carried == null) return false;
        for (var e : required.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) continue;
            Integer have = carried.get(norm(e.getKey()));
            if (have == null || have < e.getValue()) return false;
        }
        return true;
    }

    /** Shortfall per required offering (material name -> still needed); empty when the offerings are complete. */
    public static java.util.Map<String, Integer> offeringsMissing(java.util.Map<String, Integer> carried,
                                                                  java.util.Map<String, Integer> required) {
        java.util.Map<String, Integer> missing = new java.util.LinkedHashMap<>();
        if (required == null) return missing;
        for (var e : required.entrySet()) {
            if (e.getValue() == null || e.getValue() <= 0) continue;
            int have = carried == null ? 0 : carried.getOrDefault(norm(e.getKey()), 0);
            if (have < e.getValue()) missing.put(norm(e.getKey()), e.getValue() - have);
        }
        return missing;
    }

    /**
     * The lineage marker a grant source writes: a RITUAL grant records the
     * seeker as their own sire with the ritual marker set — the record
     * tells the truth that no one turned them; they turned themselves.
     */
    public static boolean ritualLineage(GrantSource source) {
        return source == GrantSource.RITUAL;
    }

    /** The Door 3 lineage marker: only an ACCIDENTAL_FEEDING grant writes it. */
    public static boolean accidentalLineage(GrantSource source) {
        return source == GrantSource.ACCIDENTAL_FEEDING;
    }

    /** The Vampire Church lineage marker: only a BESTOWAL grant writes it. */
    public static boolean bestowedLineage(GrantSource source) {
        return source == GrantSource.BESTOWAL;
    }

    // ------------------------------------------- the bestowal seam (§F14)

    /** What the bestowal seam (RaceManager.bestowVampire / bestowWerewolf) decided. OTHER_CURSE is the 1.4.23 mutual-exclusion refusal. */
    public enum BestowalDecision { GRANT, ALREADY_VAMPIRE, OTHER_CURSE, NO_BASE_RACE, TURNING_IN_PROGRESS, BLESSED, SIRE_CANNOT_PAY }

    /**
     * THE BESTOWAL REFUSAL DECISION (FAITH-SPEC §F14, Races 1.4.15), pure so
     * the seam pins without a server. The bestowal refuses when ANY of: the
     * recipient already carries the vampire subrace; the recipient has NO
     * base race; a turning is already in progress for the recipient; the
     * recipient is BLESSED (the caller passes Races' own FaithHook read,
     * fail-closed per the 1.4.6 discipline — hook uncertainty arrives here
     * as blocked); or the sire cannot pay the hunger cost. Checks run in
     * the brief's order; only the all-clear grants.
     */
    public static BestowalDecision bestowalDecision(boolean alreadyVampire, boolean hasRace,
                                                    boolean pendingTurning, boolean blessed,
                                                    boolean sireCanPay) {
        return bestowDecision(alreadyVampire, false, hasRace, pendingTurning, blessed, sireCanPay);
    }

    // ------------------------------------------------- staged onset

    /**
     * STAGED ONSET (Door 3): the accidentally turned pass through onset
     * stages — DESIGN DEFAULT 3 stages, one per day, the same staged shape
     * as Faith's relapse ladder (FAITH-SPEC section F13.7). Stage boundaries
     * fall on the daily cycle (04:00 America/Detroit house pattern): the
     * onset clock starts at the feeding, each stage is one stage-day long.
     * Returns stages COMPLETED so far, clamped to [0, stages].
     */
    public static int onsetStage(long onsetStartMillis, long nowMillis, int stages, long stageMillis) {
        int total = Math.max(1, stages);
        if (nowMillis <= onsetStartMillis) return 0;
        long per = Math.max(1L, stageMillis);
        long done = (nowMillis - onsetStartMillis) / per;
        return (int) Math.min(total, done);
    }

    public static boolean onsetComplete(long onsetStartMillis, long nowMillis, int stages, long stageMillis) {
        return onsetStage(onsetStartMillis, nowMillis, stages, stageMillis) >= Math.max(1, stages);
    }

    public static long onsetCompletesAt(long onsetStartMillis, int stages, long stageMillis) {
        return onsetStartMillis + Math.max(1, stages) * Math.max(1L, stageMillis);
    }

    /**
     * Inside the onset window the infection is a FRESH infection for cure
     * purposes (the cure chapter's shrine-tier rule applies).
     */
    public static boolean freshInfection(long onsetStartMillis, long nowMillis, int stages, long stageMillis) {
        return onsetStartMillis > 0 && !onsetComplete(onsetStartMillis, nowMillis, stages, stageMillis);
    }

    // ------------------------------------------- relapse restore (Races 1.4.1)

    /** What restoreVampire may do: relapse only restores what a cure provisionally lifted. */
    public enum RestoreDecision { RESTORE, ALREADY_VAMPIRE, NO_HISTORY }

    /**
     * The restore decision (FAITH-SPEC \u00a7F13.7 stage 4, R49). Already a vampire:
     * idempotent no-op success. A cured vampire (vampire history on record):
     * restore through the grant door. No vampire history at all: refuse
     * cleanly \u2014 relapse is not a turning door for the never-turned.
     */
    public static RestoreDecision restoreDecision(boolean alreadyVampire, boolean hasVampireHistory) {
        if (alreadyVampire) return RestoreDecision.ALREADY_VAMPIRE;
        return hasVampireHistory ? RestoreDecision.RESTORE : RestoreDecision.NO_HISTORY;
    }

    /** Relapse stages are Faith-owned numbers; Races only clamps what it reads. */
    public static int clampRelapseStage(int stage) {
        return Math.max(0, Math.min(4, stage));
    }

    public static String relapseStageName(int stage) {
        return switch (clampRelapseStage(stage)) {
            case 1 -> "THE STIRRING";
            case 2 -> "THE THIRST";
            case 3 -> "THE SHADOW";
            case 4 -> "FULL RELAPSE";
            default -> "NONE";
        };
    }

    /** Stage 1 THE STIRRING: the night package (night senses / night strength-speed) creeps back. */
    public static boolean relapseNightPackage(int stage) { return clampRelapseStage(stage) >= 1; }

    /** Stage 2 THE THIRST: feeding returns (the bite feeds again; ordinary food fades). */
    public static boolean relapseFeeding(int stage) { return clampRelapseStage(stage) >= 2; }

    /** Stage 3 THE SHADOW: the sun axis returns (sunlight harms, shade shelters). */
    public static boolean relapseSunAxis(int stage) { return clampRelapseStage(stage) >= 3; }

    /** Stage 3 THE SHADOW: sleep/phantom rules re-attach (the vampire sleep axis — since 1.4.18, the day-only window). */
    public static boolean relapseSleepPhantom(int stage) { return clampRelapseStage(stage) >= 3; }

    // ------------------------------------------------------------- migration

    /**
     * Load-time migration for legacy records whose race is the old standalone
     * VAMPIRE. Tyler's is settled (TREANT + Vampire = the Cursed Treant);
     * every other holder gets the one-time base-race choice prompt.
     */
    public static MigrationAction migrationFor(String uuid, String raceId) {
        if (!"VAMPIRE".equals(norm(raceId))) return MigrationAction.NONE;
        if (TYLER_UUID.equalsIgnoreCase(uuid == null ? "" : uuid.trim())) {
            return MigrationAction.TYLER_CURSED_TREANT;
        }
        return MigrationAction.PROMPT_BASE_CHOICE;
    }
}
