package com.argutus.races;

import java.util.List;

/**
 * Pure decisions for the NINE additional morph unlock avenues
 * (1.4.17 expansion, Tyler's "Yes it all", 2026-12-03). Together with
 * manifestation, the church rite, and sire inheritance, the unlock
 * system has TWELVE channels — and every one of them writes the SAME
 * per-form unlock record through RaceManager.grantForm. One unlock
 * state, many doors. Every avenue is a config-gated module
 * (morph.avenues.<name>.enabled); the enabled flag reaches these
 * functions as an input, so each decision is fully unit-testable.
 *
 * The unlock model is PER-FORM (Tyler's design change): channels
 * grant SPECIFIC forms — a church bestows its trait's form, a relic
 * grants its creature's form, a feat grants the form whose nature
 * was lived, mentorship teaches the mentor's form, the deep drink
 * grants the bat — regardless of the recipient's race.
 */
public final class AvenueLogic {

    private AvenueLogic() {
    }

    // ------------------------------------------------------- mentorship

    public enum TeachDecision { OK, DISABLED, SELF, TEACHER_LACKS_FORM, TARGET_HAS_FORM, ON_COOLDOWN }

    /**
     * MENTORSHIP: a holder personally initiates another player. The
     * cost lands on the TEACHER — a long config cooldown (default 7
     * real days) — so teaching can never become a faucet.
     */
    public static TeachDecision teachDecision(boolean enabled, boolean self, boolean teacherHasForm,
                                              boolean targetHasForm, boolean cooldownReady) {
        if (!enabled) return TeachDecision.DISABLED;
        if (self) return TeachDecision.SELF;
        if (!teacherHasForm) return TeachDecision.TEACHER_LACKS_FORM;
        if (targetHasForm) return TeachDecision.TARGET_HAS_FORM;
        if (!cooldownReady) return TeachDecision.ON_COOLDOWN;
        return TeachDecision.OK;
    }

    // ------------------------------------------------------- NPC mentors

    public enum InitiateDecision { OK, DISABLED, CITIZEN_LACKS_FORM, TARGET_HAS_FORM, ON_COOLDOWN }

    /**
     * NPC MENTORS (races-side): a citizen carrier initiates a
     * petitioner. Same teacher-side cooldown discipline as player
     * mentorship. Whether a citizen DECIDES to offer is NPCs-plugin
     * behavior (follow-up); this is the state + checks it drives.
     */
    public static InitiateDecision initiateDecision(boolean enabled, boolean citizenHasForm,
                                                    boolean targetHasForm, boolean cooldownReady) {
        if (!enabled) return InitiateDecision.DISABLED;
        if (!citizenHasForm) return InitiateDecision.CITIZEN_LACKS_FORM;
        if (targetHasForm) return InitiateDecision.TARGET_HAS_FORM;
        if (!cooldownReady) return InitiateDecision.ON_COOLDOWN;
        return InitiateDecision.OK;
    }

    // ------------------------------------------------------- sites

    /** A config-defined sacred/legendary site (wild sites + pilgrimage share the shape). */
    public record Site(MorphForm form, String world, double x, double y, double z, double radius) {
    }

    /** The form whose site (if any) contains this point, else null. Pure config geometry. */
    public static MorphForm siteAt(List<Site> sites, String world, double x, double y, double z) {
        if (sites == null || world == null) return null;
        for (Site site : sites) {
            if (site == null || site.form() == null || !world.equals(site.world())) continue;
            double dx = x - site.x(), dy = y - site.y(), dz = z - site.z();
            if (Math.sqrt(dx * dx + dy * dy + dz * dz) <= site.radius()) return site.form();
        }
        return null;
    }

    // ------------------------------------------------------- faction honor

    public enum HonorDecision { OK, DISABLED, NOT_LEADER, LEADER_LACKS_FORM, TARGET_HAS_FORM }

    /**
     * FACTION HONOR: a faction leader bestows the unlock as an honor
     * on a member of their own faction. The leadership fact comes from
     * the Factions hook (the leader of the RECIPIENT's faction must be
     * the bestower). A treasury cost is NOT in this decision — the
     * Factions hook exposes no treasury write (flagged follow-up).
     */
    public static HonorDecision honorDecision(boolean enabled, boolean isLeaderOfTargetsFaction,
                                              boolean leaderHasForm, boolean targetHasForm) {
        if (!enabled) return HonorDecision.DISABLED;
        if (!isLeaderOfTargetsFaction) return HonorDecision.NOT_LEADER;
        if (!leaderHasForm) return HonorDecision.LEADER_LACKS_FORM;
        if (targetHasForm) return HonorDecision.TARGET_HAS_FORM;
        return HonorDecision.OK;
    }

    // ------------------------------------------------------- the deep drink

    public enum DeepDrinkDecision { ELIGIBLE, DISABLED, DRINKER_HAS_BAT, TARGET_NOT_CARRIER, TARGET_IS_SIRE, IN_DEBT }

    /**
     * THE DEEP DRINK (vampires): drinking from a carrier vampire who
     * is NOT your sire. Eligibility is pure; the success roll is the
     * caller's (config chance), and failure carries a real consequence
     * (blood debt — see RaceManager). A drinker who already holds the
     * bat has nothing to gain and never triggers it; drinking your own
     * sire is the ordinary lineage, not the deep drink.
     */
    public static DeepDrinkDecision deepDrinkDecision(boolean enabled, boolean drinkerHasBat,
                                                      boolean targetIsVampire, boolean targetHasBat,
                                                      boolean targetIsSire, boolean inDebt) {
        if (!enabled) return DeepDrinkDecision.DISABLED;
        if (drinkerHasBat) return DeepDrinkDecision.DRINKER_HAS_BAT;
        if (!targetIsVampire || !targetHasBat) return DeepDrinkDecision.TARGET_NOT_CARRIER;
        if (targetIsSire) return DeepDrinkDecision.TARGET_IS_SIRE;
        if (inDebt) return DeepDrinkDecision.IN_DEBT;
        return DeepDrinkDecision.ELIGIBLE;
    }

    // ------------------------------------------------------- feats

    /** One thematic feat: live the form's nature, earn the form. */
    public record FeatDef(MorphForm form, String key, String name, String description, long defaultThreshold) {
    }

    /**
     * THE FEAT TABLE — one concrete feat per form (Tyler's expansion;
     * thresholds are config: morph.avenues.feats.thresholds.<key>).
     * Counters are quiet and server-tracked in the player's record.
     */
    public static final List<FeatDef> FEATS = List.of(
            new FeatDef(MorphForm.BAT, "night-vigil", "The Night Vigil",
                    "Survive a full night under the open sky, dusk to dawn, unsheltered.", 1),
            new FeatDef(MorphForm.DOLPHIN, "long-swim", "The Long Swim",
                    "Swim 3,000 blocks in open water.", 3000),
            new FeatDef(MorphForm.PARROT, "high-roost", "The High Roost",
                    "Rise to Y=240 in the open air.", 240),
            new FeatDef(MorphForm.GOAT, "the-summit", "The Summit",
                    "Stand on solid ground at Y=180 or higher.", 180),
            new FeatDef(MorphForm.BLAZE, "baptism-of-fire", "The Baptism of Fire",
                    "Endure 30 cumulative seconds in lava and live.", 30),
            new FeatDef(MorphForm.BEE, "hundred-harvests", "The Hundred Harvests",
                    "Harvest 100 mature crops.", 100),
            new FeatDef(MorphForm.RABBIT, "fleetfoot", "Fleetfoot",
                    "Sprint 5,000 blocks on foot.", 5000),
            new FeatDef(MorphForm.HOGLIN, "thick-hide", "Thick Hide",
                    "Survive 200 hearts of damage over your life.", 200),
            new FeatDef(MorphForm.IRON_GOLEM, "the-long-vigil", "The Long Vigil",
                    "Stand guard near villagers for 30 cumulative minutes.", 30),
            new FeatDef(MorphForm.ALLAY, "kindred-song", "Kindred Song",
                    "Commune with wild allays for 60 cumulative seconds.", 60),
            new FeatDef(MorphForm.HORSE, "the-long-road", "The Long Road",
                    "Travel 10,000 blocks on foot.", 10000),
            new FeatDef(MorphForm.SKELETON, "hundred-bones", "The Hundred Bones",
                    "Kill 100 skeletons.", 100),
            new FeatDef(MorphForm.WOLF, "the-long-hunt", "The Long Hunt",
                    "Kill 100 prey animals of the wild.", 100));

    public static FeatDef featFor(MorphForm form) {
        if (form == null) return null;
        for (FeatDef def : FEATS) {
            if (def.form() == form) return def;
        }
        return null;
    }

    public static FeatDef featByKey(String key) {
        if (key == null) return null;
        for (FeatDef def : FEATS) {
            if (def.key().equals(key)) return def;
        }
        return null;
    }

    /** A feat completes when its quiet counter reaches the (config) threshold. */
    public static boolean featComplete(long progress, long threshold) {
        return threshold > 0 && progress >= threshold;
    }

    /**
     * THE HUNDRED BONES' COUNT (1.4.22): which slain creature types
     * feed the skeleton feat's counter. Both bone-walkers count — the
     * wither skeleton IS a skeleton (Tyler's ruling); one kill, one
     * point, no bonus for the nastier brother. The decision takes the
     * entity type NAME (the proxyDamageRoutes pattern) so it stays
     * headless-testable; whether the kill was a PLAYER's to claim is
     * the caller's fact (the death event's killer).
     */
    /** THE LONG HUNT (1.4.23): prey animals of the wild — the wolf feat's counted kills. */
    public static boolean longHuntKill(String entityTypeName) {
        if (entityTypeName == null) return false;
        return switch (entityTypeName.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "COW", "PIG", "SHEEP", "CHICKEN", "RABBIT", "GOAT" -> true;
            default -> false;
        };
    }

    public static boolean hundredBonesKill(String entityTypeName) {
        return "SKELETON".equalsIgnoreCase(entityTypeName)
                || "WITHER_SKELETON".equalsIgnoreCase(entityTypeName);
    }

    // ------------------------------------------------------- relics

    /** One config drop row: killing MOB drops FORM's relic at CHANCE. */
    public record RelicDrop(String mobType, MorphForm form, double chance) {
    }

    /**
     * DEFAULT RELIC DROPS: the creature carries its own relic, rarely
     * (config morph.avenues.relics.drops overrides per mob). Relics
     * are ordinary tradeable items — no soulbinding.
     */
    public static final List<RelicDrop> DEFAULT_DROPS = List.of(
            new RelicDrop("BAT", MorphForm.BAT, 0.01),
            new RelicDrop("PARROT", MorphForm.PARROT, 0.05),
            new RelicDrop("GOAT", MorphForm.GOAT, 0.02),
            new RelicDrop("BLAZE", MorphForm.BLAZE, 0.02),
            new RelicDrop("DOLPHIN", MorphForm.DOLPHIN, 0.02),
            new RelicDrop("BEE", MorphForm.BEE, 0.02),
            new RelicDrop("RABBIT", MorphForm.RABBIT, 0.05),
            new RelicDrop("HOGLIN", MorphForm.HOGLIN, 0.03),
            new RelicDrop("IRON_GOLEM", MorphForm.IRON_GOLEM, 0.02),
            new RelicDrop("ALLAY", MorphForm.ALLAY, 0.05),
            new RelicDrop("HORSE", MorphForm.HORSE, 0.01));

    /** The drop row for a slain mob type, else null. */
    public static RelicDrop relicDropFor(String mobType, List<RelicDrop> table) {
        if (mobType == null || table == null) return null;
        for (RelicDrop drop : table) {
            if (drop.mobType().equalsIgnoreCase(mobType)) return drop;
        }
        return null;
    }

    /** The relic roll: a uniform roll under the chance drops. */
    public static boolean relicDrops(double roll, double chance) {
        return chance > 0 && roll < chance;
    }
}
