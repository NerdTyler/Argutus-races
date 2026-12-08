package com.argutus.races;

/**
 * THE MORPH TABLE (1.4.17, Tyler's rulings 2026-12-03): each race's other
 * shape — a REAL vanilla creature. Pure data, no Bukkit types: the entity
 * type is carried as its {@code EntityType} name and resolved by the
 * Bukkit layer (MorphManager), so the whole table unit-tests headless.
 *
 * The approved table (Tyler, verbatim — do not retune):
 *   Vampire (subrace) -> Bat, Aarakocra -> Parrot, Tiefling -> Goat,
 *   Demon -> Blaze, Merfolk -> Dolphin, Treant -> Bee, Halfling -> Rabbit,
 *   Orc -> Hoglin, Dwarf -> Iron Golem, Elf -> Allay, Human -> Horse.
 * (Dwarf was Silverfish in an earlier draft of the ruling; Tyler replaced
 * it with Iron Golem — one form per race, golem final.)
 *
 * VAMPIRE PRECEDENCE: vampirism is a subrace overlay, and a vampire's
 * shape is the BAT whatever the base race underneath — a Treant carrying
 * the Vampire subrace morphs to Bat, never Bee (Tyler's own Cursed
 * Treant is the canonical case). The legacy base-VAMPIRE race reads Bat
 * by the same row.
 *
 * Scale is the player's SCALE attribute base value while morphed (the
 * 1.4.16 mechanism): the animal's approximate size, so the player
 * genuinely fits the gaps the animal fits — a bat at 0.5 stands 0.9
 * blocks tall and passes a 1-block hole (Tyler's explicit ruling). The
 * Iron Golem is the one form that scales UP (2.7 blocks tall at 1.5);
 * it fits nothing small, and exiting restores the dwarf's 0.85.
 *
 * {@code hostile} marks the forms vanilla reads as a hostile presence
 * (Blaze, Hoglin, Skeleton) — the read Argutus NPCs guards use through
 * the RaceManager seam. The Iron Golem is NOT hostile: the world reads
 * it as a guardian.
 *
 * THE SKELETON (1.4.22, Tyler's order 2026-12-07): the table's first
 * FEAT-ONLY row — no race is born to it (forIdentity/baseForm never
 * yield it); the shape is earned by any race through The Hundred
 * Bones feat (AvenueLogic), or not held at all. Two of Tyler's
 * rulings ride the row: the shape does NOT burn in daylight (see
 * MorphLogic.daylightBurnExempt), and it fights at range — BOWSHOT,
 * the second ranged signature after the Blaze's FIREBALL.
 */
public enum MorphForm {
    BAT("Bat", "BAT", 0.5, true, false, 1.0, 0.12f, false,
            "You dreamed of wings, and woke with the ceiling too close.", 6, 1, MorphSignature.NONE),
    PARROT("Parrot", "PARROT", 0.5, true, false, 1.0, 0.10f, false,
            "You dreamed of bright feathers and a voice that was yours and not yours.", 6, 1, MorphSignature.NONE),
    GOAT("Goat", "GOAT", 0.7, false, false, 1.1, 0.10f, false,
            "You dreamed of horns knocking sparks off stone.", 10, 2, MorphSignature.KNOCKBACK),
    BLAZE("Blaze", "BLAZE", 1.0, true, false, 1.0, 0.08f, true,
            "You dreamed of fire that did not burn you, and woke warm.", 20, 6, MorphSignature.FIREBALL),
    DOLPHIN("Dolphin", "DOLPHIN", 0.6, false, true, 1.0, 0.10f, false,
            "You dreamed of deep water calling your true name.", 10, 3, MorphSignature.RAM),
    BEE("Bee", "BEE", 0.35, true, false, 1.0, 0.10f, false,
            "You dreamed of wings too small to matter, and woke smelling flowers.", 10, 2, MorphSignature.STING),
    RABBIT("Rabbit", "RABBIT", 0.3, false, false, 1.3, 0.10f, false,
            "You dreamed of long ears and a heart like a drum.", 3, 1, MorphSignature.NONE),
    HOGLIN("Hoglin", "HOGLIN", 0.8, false, false, 1.15, 0.10f, true,
            "You dreamed of tusks, and woke with your jaw aching.", 40, 6, MorphSignature.KNOCKBACK),
    IRON_GOLEM("Iron Golem", "IRON_GOLEM", 1.5, false, false, 0.9, 0.10f, false,
            "You dreamed of iron patience, of standing guard a hundred years.", 100, 15, MorphSignature.LAUNCH),
    ALLAY("Allay", "ALLAY", 0.35, true, false, 1.0, 0.10f, false,
            "You dreamed of music only you could hear, and something small dancing to it.", 20, 1, MorphSignature.NONE),
    HORSE("Horse", "HORSE", 0.9, false, false, 1.6, 0.10f, false,
            "You dreamed of open ground and the wind going past your ears.", 15, 2, MorphSignature.NONE),
    SKELETON("Skeleton", "SKELETON", 1.0, false, false, 1.0, 0.10f, true,
            "You dreamed of bones that remembered marching, and woke with your teeth keeping time.", 20, 3, MorphSignature.BOWSHOT),
    /**
     * THE WOLF (1.4.23, Tyler's order 2026-12-08): the WEREWOLF subrace's
     * primary shape, appended LAST so every earlier row's ordinal (and
     * every stored form name) is untouched. Form health 20 (the tamed
     * wolf's pool), melee only — no signature projectile; the wolf's
     * bite IS the attack (vanilla wolf damage 4). NOT hostile-read by
     * default: {@code hostile} stays false, and the forced full-moon
     * state raises the hostile read dynamically (MorphLogic.readsHostile
     * with the forced flag) rather than in this table. SIZE: Tyler's
     * ruling (2026-12-08, same day) — the shape is TWICE vanilla size
     * (defaultScale 2.0), a WEREWOLF, not a wolf: it towers over
     * players and will not fit a 2-block door in form.
     */
    WOLF("Wolf", "WOLF", 2.0, false, false, 1.0, 0.10f, false,
            "You dreamed of running on four feet under a full moon, and woke with the taste of the hunt.", 20, 4, MorphSignature.NONE);

    /** A form's signature attack rider (Tyler's combat ruling: morphs fight as the creature). */
    public enum MorphSignature {
        NONE,
        /** Heavy knockback on hit (Goat ram, Hoglin slam). */
        KNOCKBACK,
        /** Launches the victim upward (Iron Golem slam). */
        LAUNCH,
        /** Venom on hit (Bee sting — damage plus poison). */
        STING,
        /** A ranged fireball volley on the attack input (Blaze). */
        FIREBALL,
        /** A single true arrow loosed on the attack input (Skeleton). */
        BOWSHOT,
        /** A ramming charge in its element (Dolphin in water: bonus damage + knockback). */
        RAM
    }

    private final String displayName;
    private final String entityTypeName;
    private final double defaultScale;
    private final boolean flies;
    private final boolean swimmer;
    private final double walkSpeedMultiplier;
    private final float flySpeed;
    private final boolean hostile;
    private final String omenLine;
    private final double formHealth;
    private final double attackDamage;
    private final MorphSignature signature;

    MorphForm(String displayName, String entityTypeName, double defaultScale,
              boolean flies, boolean swimmer, double walkSpeedMultiplier, float flySpeed,
              boolean hostile, String omenLine,
              double formHealth, double attackDamage, MorphSignature signature) {
        this.displayName = displayName;
        this.entityTypeName = entityTypeName;
        this.defaultScale = defaultScale;
        this.flies = flies;
        this.swimmer = swimmer;
        this.walkSpeedMultiplier = walkSpeedMultiplier;
        this.flySpeed = flySpeed;
        this.hostile = hostile;
        this.omenLine = omenLine;
        this.formHealth = formHealth;
        this.attackDamage = attackDamage;
        this.signature = signature;
    }

    public String displayName() { return displayName; }
    /** The {@code EntityType} name of the proxy creature (resolved by the Bukkit layer). */
    public String entityTypeName() { return entityTypeName; }
    /** SCALE base value while morphed, before any config override. */
    public double defaultScale() { return defaultScale; }
    /** Flying forms (Bat, Parrot, Blaze, Bee, Allay) are granted flight while morphed. */
    public boolean flies() { return flies; }
    /** The Dolphin: no flight, but fast swim in water. */
    public boolean swimmer() { return swimmer; }
    /** Ground gait relative to a player's normal walk (Horse fast, Iron Golem ponderous). */
    public double walkSpeedMultiplier() { return walkSpeedMultiplier; }
    public float flySpeed() { return flySpeed; }
    /** Vanilla reads this shape as a hostile presence (the NPC-guard read). */
    public boolean hostile() { return hostile; }
    /** The one-time manifestation omen for this shape (no UI badge — the carrier dreams it). */
    public String omenLine() { return omenLine; }
    /**
     * The form-health pool (Tyler's combat ruling, CONFIRMED settled):
     * the creature's VANILLA max HP. In form, damage drains this pool
     * first; at zero the form breaks and excess damage hits the player.
     */
    public double formHealth() { return formHealth; }
    /**
     * The creature's own attack damage (Tyler's combat ruling): in
     * form the player's gear does not apply — attacks land with THIS
     * number. Creatures that never attack in vanilla (Bat, Parrot,
     * Rabbit, Allay, Horse) carry a token feeble value — small forms
     * are genuinely weak; that is the point.
     */
    public double attackDamage() { return attackDamage; }
    /** The signature rider on this form's attacks. */
    public MorphSignature signature() { return signature; }

    /**
     * THE mapping, one home: a vampire's shape is the Bat whatever the
     * base race (vampire precedence); otherwise the base race's row.
     * Null when there is no identity to shape (no base race and not a
     * vampire). A legacy base-VAMPIRE record reads Bat by its own row.
     */
    public static MorphForm forIdentity(Race baseRace, boolean vampire) {
        if (vampire) return BAT;
        return baseForm(baseRace);
    }

    /**
     * The two-curse mapping (1.4.23): a werewolf's primary shape is the
     * WOLF whatever the base race underneath — the exact mirror of
     * vampire -> BAT. The curses are mutually exclusive, so vampire and
     * werewolf never both hold; vampire is checked first only because
     * the legacy row order puts it there.
     */
    public static MorphForm forIdentity(Race baseRace, boolean vampire, boolean werewolf) {
        if (vampire) return BAT;
        if (werewolf) return WOLF;
        return baseForm(baseRace);
    }

    /** The subrace-enum mapping: the carried subrace's primary form wins over the base race's row. */
    public static MorphForm forIdentity(Race baseRace, Subrace subrace) {
        return forIdentity(baseRace, subrace == Subrace.VAMPIRE, subrace == Subrace.WEREWOLF);
    }

    /**
     * The BASE race's own form, ignoring vampirism (per-form model: a
     * vampire's native forms are this PLUS the bat — the bat is the
     * default, never a replacement).
     */
    public static MorphForm baseForm(Race baseRace) {
        if (baseRace == null) return null;
        return switch (baseRace) {
            case HUMAN -> HORSE;
            case ELF -> ALLAY;
            case DWARF -> IRON_GOLEM;
            case VAMPIRE -> BAT; // legacy base race, no subrace flag read
            case WEREWOLF -> WOLF; // legacy/effective row, no subrace flag read
            case ORC -> HOGLIN;
            case HALFLING -> RABBIT;
            case TIEFLING -> GOAT;
            case MERFOLK -> DOLPHIN;
            case DEMON -> BLAZE;
            case AARAKOCRA -> PARROT;
            case TREANT -> BEE;
        };
    }

    public static MorphForm fromName(String s) {
        if (s == null) return null;
        try {
            return MorphForm.valueOf(s.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
