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
     * is always somebody's campaign). The no-passive-spread invariant test
     * asserts this enum never grows such a value.
     */
    public enum GrantSource { SELECTION, TURNING, MOD_HOOK, ADMIN, MIGRATION }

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
        return norm(baseRaceId);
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
