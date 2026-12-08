package com.argutus.races;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The morph system's pure decisions (1.4.17) — everything the Bukkit
 * layer (MorphManager, RaceManager, RaceCommand) computes is decided
 * here and unit-tested headless, in the RaceScale/SpeedCap pattern.
 *
 * THE UNLOCK CHANNELS (Tyler's rulings, 2026-12-03):
 *  1. MANIFESTATION — one random roll per character, ever (race-set /
 *     turning time, or first login after 1.4.17 for existing
 *     characters); config chance, default 7%. The roll is a pure
 *     function of the character's UUID, so both servers always agree
 *     and the stored result never re-rolls.
 *  2. CHURCH RITE — a church (an ArgutusFaith religion) carries ONE
 *     morph trait, designated by its founder from the form the founder
 *     personally holds; the rite at a temple of that church, with an
 *     offering, unlocks the shape for a seeker whose form it is.
 *  3. VAMPIRE LINEAGE — a vampire may bat-morph while their recorded
 *     sire HOLDS the unlock: a live check at morph time, never a
 *     snapshot (RaceManager walks the sire line).
 *  4. VAMPIRE CHURCHES — a vampire church (founder-stamped, §F14)
 *     whose founder holds the bat trait bestows bat morph on vampires
 *     through the rite, whether or not a trait was designated.
 *  5. GRANT — Tyler's own character holds the unlock outright (settled
 *     in RaceManager, mirroring the Cursed Treant migration).
 *
 * NO SHIFT COOLDOWN exists anywhere in this system — flickering
 * (rapid repeated shifting) is explicitly allowed (Tyler's ruling);
 * {@link #canMorph} takes no time input precisely so no cooldown can
 * hide in it.
 */
public final class MorphLogic {

    private MorphLogic() {}

    // ------------------------------------------------------- manifestation

    /**
     * The manifestation roll's raw value in [0,1) for a character: a
     * splitmix64 mix of the UUID's two halves. Deterministic across
     * JVMs and servers (no identity hashes, no seeds from the clock),
     * so the roll is the same everywhere and only ever needs storing
     * once.
     */
    public static double manifestationValue(UUID uuid) {
        if (uuid == null) return 1.0; // no character, no manifestation
        long z = uuid.getMostSignificantBits() ^ (uuid.getLeastSignificantBits() * 0x9E3779B97F4A7C15L);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        // Top 53 bits -> [0,1), the double mantissa's full precision.
        return (z >>> 11) * 0x1.0p-53;
    }

    /** True when the character's one roll manifests the shape at the configured chance. */
    public static boolean manifests(UUID uuid, double chance) {
        if (uuid == null) return false;
        double c = Double.isNaN(chance) ? 0.0 : Math.max(0.0, Math.min(1.0, chance));
        return manifestationValue(uuid) < c;
    }

    /**
     * The vampire turning roll (per-form model): an INDEPENDENT roll
     * from the base-race roll — the same UUID salted differently, so a
     * character can be born with the bat, with their base shape, with
     * both, or with neither, and both servers always agree on each.
     */
    public static boolean manifestsBat(UUID uuid, double chance) {
        if (uuid == null) return false;
        double c = Double.isNaN(chance) ? 0.0 : Math.max(0.0, Math.min(1.0, chance));
        UUID salted = new UUID(uuid.getMostSignificantBits() ^ 0x9E3779B97F4A7C15L,
                uuid.getLeastSignificantBits());
        return manifestationValue(salted) < c;
    }

    // ------------------------------------------------------------- the gate

    /**
     * THE morph gate, one home: a character may take their shape when
     * they HOLD the unlock (manifestation, rite, or grant — the stored
     * fact), or — vampires only — when their sire line currently holds
     * it (the live lineage check, computed by RaceManager). No time
     * input: there is no cooldown to consult (Tyler's ruling).
     */
    public static boolean canMorph(boolean storedUnlock, boolean vampire, boolean sireLineHolds) {
        if (storedUnlock) return true;
        return vampire && sireLineHolds;
    }

    /** Per-form access: a stored grant for THIS form, or (the bat only) a live sire line. */
    public static boolean formAccessible(boolean storedGrant, MorphForm form, boolean vampire,
                                         boolean sireLineHolds) {
        return storedGrant || (form == MorphForm.BAT && vampire && sireLineHolds);
    }

    /**
     * Per-form access, two-curse shape (1.4.23): the wolf is the
     * werewolf's by the curse itself — a carried WEREWOLF subrace IS
     * the wolf's unlock (the full moon must always be able to force a
     * shape the carrier holds), exactly as a stored grant would be.
     */
    public static boolean formAccessible(boolean storedGrant, MorphForm form, boolean vampire,
                                         boolean sireLineHolds, boolean werewolf) {
        return formAccessible(storedGrant, form, vampire, sireLineHolds)
                || (form == MorphForm.WOLF && werewolf);
    }

    /**
     * The manifestation roll for the wolf (1.4.23): independent of both
     * the base roll and the bat roll — the same UUID salted a third way,
     * so a character can be born with any combination of the three.
     */
    public static boolean manifestsWolf(UUID uuid, double chance) {
        if (uuid == null) return false;
        double c = Double.isNaN(chance) ? 0.0 : Math.max(0.0, Math.min(1.0, chance));
        UUID salted = new UUID(uuid.getMostSignificantBits(),
                uuid.getLeastSignificantBits() ^ 0x9E3779B97F4A7C15L);
        return manifestationValue(salted) < c;
    }

    /**
     * THE DEFAULT-FORM RULE (Tyler's per-form design): plain /morph
     * takes — for a vampire, the BAT whenever it is accessible (stored
     * or sire-line); otherwise the last-used form if still held; else
     * the native form if held; else any held form (enum order, so
     * both servers agree); else nothing.
     */
    public static MorphForm defaultFormPick(boolean vampire, boolean batAccessible,
                                            MorphForm lastUsed, java.util.Set<MorphForm> held,
                                            MorphForm nativeForm) {
        if (vampire && batAccessible) return MorphForm.BAT;
        if (lastUsed != null && held != null && held.contains(lastUsed)) return lastUsed;
        if (nativeForm != null && held != null && held.contains(nativeForm)) return nativeForm;
        if (held != null) {
            for (MorphForm form : MorphForm.values()) {
                if (held.contains(form)) return form;
            }
        }
        return null;
    }

    /**
     * The default-form rule with the werewolf (1.4.23): a werewolf's
     * WOLF comes first, exactly as a vampire's BAT does — the curse's
     * own shape is the default. (The curses are mutually exclusive, so
     * the two first-rules never compete.) The wolf is accessible by the
     * curse itself, so it needs no held-set membership to be picked.
     */
    public static MorphForm defaultFormPick(boolean vampire, boolean batAccessible,
                                            boolean werewolf,
                                            MorphForm lastUsed, java.util.Set<MorphForm> held,
                                            MorphForm nativeForm) {
        if (werewolf) return MorphForm.WOLF;
        return defaultFormPick(vampire, batAccessible, lastUsed, held, nativeForm);
    }

    // ------------------------------------------------------------- combat

    /**
     * THE FORM-HEALTH POOL (Tyler's combat ruling): in form, incoming
     * damage drains the form's own health pool — the creature's
     * vanilla HP — first. The player is untouched while the pool
     * lasts; when the pool empties the form BREAKS and only the
     * EXCESS spills onto the player. Returns {poolRemaining, excess}.
     */
    public static double[] poolAbsorb(double pool, double damage) {
        double remaining = Math.max(0.0, pool - Math.max(0.0, damage));
        double excess = Math.max(0.0, damage - Math.max(0.0, pool));
        return new double[]{remaining, excess};
    }

    /**
     * THE SIGNATURE SHOT (1.4.22): whether a projectile loosed by a
     * morphed player is the form's OWN signature shot — the Blaze's
     * small fireball, the Skeleton's arrow — and so lands at its
     * pinned damage instead of dying under the standing rule that a
     * morph's projectiles are cancelled (creatures do not shoot bows;
     * these two ARE the creature shooting). The decision takes the
     * projectile's entity type NAME (the proxyDamageRoutes pattern)
     * so it stays headless-testable.
     */
    public static boolean signatureShot(MorphForm form, String projectileTypeName) {
        if (form == null || projectileTypeName == null) return false;
        return switch (form.signature()) {
            case FIREBALL -> "SMALL_FIREBALL".equals(projectileTypeName);
            case BOWSHOT -> "ARROW".equals(projectileTypeName);
            default -> false;
        };
    }

    // ---------------------------------------------------------------- rite

    /** The church rite's verdicts, in refusal order. */
    public enum RiteDecision {
        GRANT, VAMPIRE_BESTOWS, ALREADY_UNLOCKED, NO_CHURCH, TRAIT_MISMATCH, MISSING_OFFERINGS
    }

    /**
     * The rite decision, per-form (channels 2 + 4): the church bestows
     * the form of ITS trait to any worthy supplicant, whatever their
     * race — the seeker needs no shape of their own. Channel 4 rides
     * alongside: a vampire church whose founder holds the bat bestows
     * the bat on vampires. Already holding the form on offer settles
     * it before cost; the offering is demanded only when a grant
     * would actually land. The trait check reveals nothing about any
     * other church (discovery rule): the inputs are this church's
     * facts only.
     */
    public static RiteDecision riteDecision(boolean churchPresent, boolean hasTrait,
                                            boolean alreadyHasTraitForm, boolean vampireChurchBestows,
                                            boolean alreadyHasBat, boolean offeringsPresent) {
        if (!churchPresent) return RiteDecision.NO_CHURCH;
        if (hasTrait && alreadyHasTraitForm) return RiteDecision.ALREADY_UNLOCKED;
        if (!hasTrait && vampireChurchBestows && alreadyHasBat) return RiteDecision.ALREADY_UNLOCKED;
        if (!hasTrait && !vampireChurchBestows) return RiteDecision.TRAIT_MISMATCH;
        if (!offeringsPresent) return RiteDecision.MISSING_OFFERINGS;
        return hasTrait ? RiteDecision.GRANT : RiteDecision.VAMPIRE_BESTOWS;
    }

    /** The founder-designation verdicts (a church's trait is set by its founder, from a form they hold). */
    public enum DesignateDecision { OK, NOT_FOUNDER, NO_FORM, NOT_UNLOCKED, FOUNDER_GATED }

    /**
     * Designation: only the church's founder, only a founder who HAS a
     * shape, only a founder who personally HOLDS the unlock for it
     * ("from forms the founder personally holds" — a church cannot
     * teach what its founder merely is), and — the founder-agnostic
     * gate — an NPC-citizen founder only in an NPC faction (see
     * {@link #founderGatePermits}).
     */
    public static DesignateDecision designateDecision(boolean isFounder, boolean hasForm,
                                                      boolean holdsUnlock, boolean founderPermitted) {
        if (!isFounder) return DesignateDecision.NOT_FOUNDER;
        if (!hasForm) return DesignateDecision.NO_FORM;
        if (!holdsUnlock) return DesignateDecision.NOT_UNLOCKED;
        if (!founderPermitted) return DesignateDecision.FOUNDER_GATED;
        return DesignateDecision.OK;
    }

    // ------------------------------------------------- denial messaging

    /**
     * The /morph denial kinds (Tyler's ruling, 2026-12-03): a
     * locked player who tries to morph is always TOLD — never a silent
     * no-op, never a bare error — in the world's voice, with the
     * BORN-WITH-IT framing: the gift is innate, carried in the blood
     * from birth; those without it simply weren't born with it, and
     * their paths are the church rite or, for vampires, a sire whose
     * line carries it. The lines gesture at the paths WITHOUT giving
     * away the map — no holder, church, or trait is ever named (the
     * no-directory rule). A vampire is told apart by their line: with
     * a sire whose blood lacks the gift, the LINE is named as the
     * blocker, so the lineage rule is legible when it binds.
     */
    public enum DenialKind { NO_SHAPE, NOT_BORN, LINE_DOES_NOT_CARRY, NO_LINE_TO_CARRY }

    /** Which denial a locked toggle attempt earns. */
    public static DenialKind denialFor(boolean hasForm, boolean vampire, boolean hasSire) {
        if (!hasForm) return DenialKind.NO_SHAPE;
        if (!vampire) return DenialKind.NOT_BORN;
        return hasSire ? DenialKind.LINE_DOES_NOT_CARRY : DenialKind.NO_LINE_TO_CARRY;
    }

    /** The exact denial lines. Pinned verbatim by MorphLogicTest. */
    public static String denialLine(DenialKind kind) {
        return switch (kind) {
            case NO_SHAPE -> "You have no shape to take — you have no race yet.";
            case NOT_BORN -> "No second shape stirs in you. The gift is not learned and cannot be made "
                    + "— it is born in the blood, and you were not born with it. What birth withheld, "
                    + "faith may yet grant: the churches keep rites that wake shapes in the willing.";
            case LINE_DOES_NOT_CARRY -> "Your line does not carry the gift. A sire passes only what "
                    + "their own blood holds — and the bat is not in theirs to give. What lineage "
                    + "denies, faith may grant: a church that carries the bat can bestow it.";
            case NO_LINE_TO_CARRY -> "You have no sire — no line whose blood could have carried the "
                    + "gift to you — and it was not born in yours. What birth and lineage both "
                    + "withhold, faith may grant: a church that carries the bat can bestow it.";
        };
    }

    /**
     * The omen's framing tail (Tyler's flavor ruling): the dream line
     * is the stirring; this line says what stirred — a gift carried in
     * the blood SINCE BIRTH, only now waking.
     */
    /**
     * The per-form denial (/morph <form> for an unearned form): the
     * same born-with-it voice — a vampire asking for the bat gets the
     * LINE messages (their blocker is their bloodline); anyone else
     * is told the shape simply is not theirs and named the kinds of
     * doors that exist, never the holders (no directory).
     */
    public static String formDenialLine(MorphForm form, boolean vampire, boolean hasSire) {
        if (form == MorphForm.BAT && vampire) {
            return denialLine(hasSire ? DenialKind.LINE_DOES_NOT_CARRY : DenialKind.NO_LINE_TO_CARRY);
        }
        return "The shape of the " + form.displayName() + " is not yours — it was not born in your "
                + "blood, and no church rite, relic, teacher, or feat has bestowed it.";
    }

    public static final String OMEN_FRAMING =
            "It has been in your blood since the day you were born. It is only now stirring awake.";

    /**
     * THE NPC-FOUNDER GATE (Tyler's narrowing, 2026-12-03): the
     * church-trait system is founder-agnostic — an NPC citizen who
     * holds a shape may found a trait church exactly as a player does
     * — but ONLY in an NPC faction. A citizen of a PLAYER-led faction
     * may personally carry and inherit a trait (rolls and sire lines
     * are unaffected); they may not found a trait church with it, so a
     * player faction's religious landscape stays under player control.
     * Player founders are never gated. An unreadable faction nature
     * reaches this function as npcLedFaction=false — citizens fail
     * CLOSED.
     */
    public static boolean founderGatePermits(boolean founderIsCitizen, boolean npcLedFaction) {
        return !founderIsCitizen || npcLedFaction;
    }

    // ------------------------------------------------------------ scale/burn

    /**
     * The SCALE base value while morphed: a valid configured value
     * wins, anything else (NaN, zero, negative) falls back to the
     * form's table value — the RaceScale.resolve discipline. Exiting
     * the form restores the race height through RaceManager's normal
     * applyAttributes write, so nothing here needs to remember it.
     */
    public static double morphScale(MorphForm form, double configured) {
        if (form == null) return RaceScale.NO_RACE_SCALE;
        if (Double.isNaN(configured) || configured <= 0.0) return form.defaultScale();
        return configured;
    }

    /**
     * Whole food points the slow morph burn has consumed after
     * {@code elapsedMillis} in form at {@code millisPerPoint} per
     * point. The default tuning (12 minutes per point) lets a full
     * hunger bar sustain the shape for roughly four hours of RP —
     * deliberately NOT the Aarakocra flight burn (Tyler's ruling:
     * the burn is slow; people may live as the animal).
     */
    public static long foodPointsBurned(long elapsedMillis, long millisPerPoint) {
        if (elapsedMillis <= 0 || millisPerPoint <= 0) return 0;
        return elapsedMillis / millisPerPoint;
    }

    // --------------------------------------------------------------- beacons

    /**
     * A church beacon renders for a player only when the church's
     * founder has lit it AND the player's own master toggle is on.
     * Rendering is per-player (packets/particles addressed to that
     * player alone) — the beacon is never a world change.
     */
    public static boolean beaconVisible(boolean churchBeaconOn, boolean playerToggleOn) {
        return churchBeaconOn && playerToggleOn;
    }

    // -------------------------------------------------- the world's reaction

    /**
     * Player-target suppression (Tyler's ruling): while morphed, mobs
     * must not target the invisible PLAYER as a player — no zombie
     * bee-lining at a "bat". Every natural targeting reason is
     * suppressed; CUSTOM (a plugin deliberately setting a target,
     * e.g. a thrall's orders) is left alone. The proxy creature is a
     * genuine entity and takes whatever attention its real type draws
     * — that half is vanilla's, not decided here.
     */
    public static boolean suppressMobTarget(boolean targetMorphed, boolean customReason) {
        return targetMorphed && !customReason;
    }

    /** The guard read: shapes vanilla treats as a hostile presence (Blaze, Hoglin, Skeleton). */
    public static boolean readsHostile(MorphForm form) {
        return form != null && form.hostile();
    }

    /**
     * The guard read with the werewolf's forced state (1.4.23): the
     * wolf is a peaceful shape normally — guards read it as hostile
     * ONLY while the full-moon forced state holds (the same decision
     * seam the Blaze/Hoglin/Skeleton read flows through, gated on the
     * forced flag). Every other form ignores the flag.
     */
    public static boolean readsHostile(MorphForm form, boolean wolfForced) {
        if (form == MorphForm.WOLF) return WerewolfLogic.wolfReadsHostile(wolfForced);
        return readsHostile(form);
    }

    /**
     * NO BURN (1.4.22, Tyler's ruling — "Add the skeleton with no
     * burn"): the shapes that never catch DAYLIGHT fire. A wild
     * skeleton burns at dawn; the earned skeleton shape does not —
     * neither the proxy creature nor the morphed player may ignite
     * or take fire damage from daylight. This is the SHAPE's own law,
     * not the vampire's: the settled morphed-vampire sun resistance
     * (1.4.19) is a different rule in a different engine and stands
     * untouched, and fire from any other source — lava, standing
     * flame, a flaming sword — burns the shape exactly as it should.
     */
    public static boolean daylightBurnExempt(MorphForm form) {
        return form == MorphForm.SKELETON;
    }

    /**
     * The bat proxy's wake state (1.4.19): a bat hangs upside down
     * while its resting flag is set, and vanilla flips that flag only
     * through the bat's own AI — which the proxy does not have (it is
     * glued to the player, AI off). So the hands sync the flag from
     * the player's ground contact: airborne (flying, falling, leaping)
     * the shape must read AWAKE, or it hangs in mid-air; standing on
     * the ground it may rest, exactly as it spawned.
     */
    public static boolean batAwake(boolean playerOnGround) {
        return !playerOnGround;
    }

    // ------------------------------------------------------- the hidden body

    /** One (viewer, morphed) pair whose hide must hold: the viewer must never see the morphed player's own body. */
    public record HidePair(UUID viewer, UUID morphed) {}

    /**
     * THE HIDE BOOKKEEPING (1.4.20): the complete set of hides that
     * must hold right now — every morphed player hidden from every
     * OTHER online player, nobody hidden from themselves. This set is
     * a pure function of (who is online, who is morphed), so it does
     * not matter HOW the world arrived at those sets: a morph that
     * began before a join, a join after a morph, a world change, a
     * respawn, a relog — recomputing the pairs always yields the same
     * answer, and the hands re-assert the whole set on every such
     * event and once a second besides. (1.4.19 wrote each hide exactly
     * once, at morph time or join time, and never again: any platform
     * tracker rebuild in between — a flying shape leaving and
     * re-entering a witness's tracking range, a dimension change —
     * silently unmade it, and the player stood visible beside their
     * own proxy until they shed the shape.)
     */
    public static Set<HidePair> hidePairs(Collection<UUID> online, Collection<UUID> morphed) {
        Set<HidePair> out = new LinkedHashSet<>();
        if (online == null || morphed == null) return out;
        for (UUID m : morphed) {
            if (m == null) continue;
            for (UUID viewer : online) {
                if (viewer == null || viewer.equals(m)) continue;
                out.add(new HidePair(viewer, m));
            }
        }
        return out;
    }

    /**
     * The invisibility skin's refresh rule (1.4.20): the effect is the
     * hide's second layer, and a morph can outlive any fixed duration
     * (a fed shape — a cursed treant drinking moonlight — holds for
     * hours), so the hands refresh it whenever it is absent or worn
     * below the last half minute. Refreshing early is harmless: the
     * effect carries no particles and no icon.
     */
    public static boolean invisibilityNeedsRefresh(boolean present, long remainingTicks) {
        return !present || remainingTicks < 20L * 30L;
    }

    // ------------------------------------------------- proxy damage routing

    /**
     * PROXY DAMAGE ROUTING (1.4.20): which damage causes suffered by a
     * proxy creature route into the owner's form pool. The proxy is a
     * genuine creature and the world may hit it — ENTITY_ATTACK,
     * PROJECTILE, FIRE, LAVA, FALL, MAGIC and the rest all route,
     * exactly as the combat ruling prescribes. Two causes NEVER
     * route, because they are not the world hitting the animal — they
     * are the glue's own artifact: SUFFOCATION and CONTACT are imposed
     * by POSITION, and the proxy has no say in its position (AI off,
     * teleported onto the player's exact spot every tick). A bat
     * whose person hugs a wall or brushes a cactus would bleed its
     * pool dry on geometry alone — and the player's own body already
     * pays those same causes itself through the player-damage path,
     * so routing the proxy's share would charge one hazard twice.
     * (Tyler, 2026-12-06: "i take damage whenever i get too close to
     * a block.") The exempt events are still CANCELLED on the creature
     * — the proxy never takes the damage itself either; it simply
     * does not bleed the pool. The decision takes the cause NAME (the
     * grave-bloom pattern) so it stays headless-testable.
     */
    public static boolean proxyDamageRoutes(String causeName) {
        return !"SUFFOCATION".equals(causeName) && !"CONTACT".equals(causeName);
    }

    // ------------------------------------------------- the self-exclusion

    /**
     * THE SELF-EXCLUSION (1.4.22, Tyler's ruling — "Let the attacks
     * work but not hit the player ghost"): a morphed player's attacks
     * must NEVER land on their OWN proxy. The shape's body is glued to
     * the player's exact position, so a swing — above all the Iron
     * Golem's, 15 damage against its own 100 pool — selects the proxy
     * as the nearest living thing, and the blow (damage AND riders)
     * routes straight back into the attacker's own form pool; enough
     * self-hits break the shape the player is standing in. The
     * decision is one comparison — the victim's registered proxy
     * owner IS the attacker — and every attack path consults it (the
     * melee re-deal and its riders, the signature projectiles, and
     * the pool-routing chokepoint), so the exclusion is generic to
     * every form, present and future. Another player's proxy is NOT
     * excluded (its owner differs: striking someone else's shape
     * works exactly as before), and a victim that is no proxy at all
     * (owner null — an ordinary mob or player) is never excluded.
     */
    public static boolean ownProxyStrike(UUID attackerId, UUID proxyOwnerId) {
        return attackerId != null && attackerId.equals(proxyOwnerId);
    }
}
