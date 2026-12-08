package com.argutus.races;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;

import java.util.Locale;

/** The eleven base races (SPEC race sheets): display data, signature spell, perk/weakness lines. */
public enum Race {
    HUMAN("Human", NamedTextColor.WHITE, Material.PLAYER_HEAD, "Rally",
            "Heal 6 HP and gain Speed I for 10s. (90s cooldown)",
            new String[]{
                    "+25% XP from all sources",
                    "Hunger drains 20% slower",
            },
            new String[]{
                    "No cons - solid everywhere, special nowhere",
            },
            "The baseline - solid everywhere, special nowhere",
            new String[]{}),
    ELF("Elf", NamedTextColor.GREEN, Material.BOW, "Entangle",
            "Root the enemy you are looking at for 3s. (60s cooldown)",
            new String[]{
                    "+10% movement speed",
                    "Fall damage halved",
                    "Arrows deal +20% damage",
                    "Night Vision in darkness",
            },
            new String[]{
                    "Max health 18 (9 hearts)",
                    "Mining Fatigue below Y=0",
            },
            "Fast, sharp-eyed surface-dweller - fragile, and hates the deep dark",
            new String[]{}),
    DWARF("Dwarf", NamedTextColor.GOLD, Material.IRON_PICKAXE, "Stoneform",
            "Resistance III for 6s, but Slowness I. (90s cooldown)",
            new String[]{
                    "Max health 24 (12 hearts)",
                    "Haste I below Y=40",
                    "Night Vision below Y=30",
                    "15% chance ores drop double",
            },
            new String[]{
                    "8% slower movement",
                    "Hunger drains 25% faster in surface daylight",
            },
            "Slow, tough miner who owns the underground",
            new String[]{}),
    VAMPIRE("Vampire", NamedTextColor.DARK_RED, Material.REDSTONE, "Summon Thrall",
            "Summon a random hostile mob (never creeper, never enderman) to fight for you for 30s. (90s cooldown)",
            new String[]{
                    "Night Vision at all times",
                    "At night: Strength I, Speed I",
                    "Lifesteal: heals 20% of melee damage dealt",
                    "Hostile mobs do not target you (unless you attack first)",
                    "Hunger does not drain at night",
                    "Feed: right-click a living mob or player with an EMPTY hand to drink blood",
                    "Feeding on a player drains THEIR hunger into yours",
            },
            new String[]{
                    "Direct sunlight damages you over time (shade, water or a helmet protects)",
                    "Normal food restores half as much hunger",
                    "Sleeps only by day, never at night — a finished day-sleep wakes you at dusk",
            },
            "Night predator that drinks blood, shuns the sun, and is ignored by the undead",
            new String[]{
                    "The bite deals NO damage - it is a drink, not an attack (2s cooldown between sips)",
                    "Undead give nothing when fed on - and vampires cannot feed on vampires",
                    "Feeding at a full hunger bar wastes the sip",
                    "Enderman blood is unstable - drinking it blinks you a few blocks away",
            }),
    ORC("Orc", NamedTextColor.DARK_GREEN, Material.IRON_AXE, "War Cry",
            "Strength II + Speed I for 8s; nearby allies gain Strength I. (90s cooldown)",
            new String[]{
                    "Max health 26 (13 hearts)",
                    "+15% melee damage",
                    "Resistance I below half health",
            },
            new String[]{
                    "25% less XP",
                    "Hunger drains 30% faster",
                    "Bows deal 20% less damage",
            },
            "Hulking brute - huge health and melee, but hungry and slow to learn",
            new String[]{}),
    HALFLING("Halfling", NamedTextColor.YELLOW, Material.GOLDEN_CARROT, "Vanish",
            "Invisibility for 6s; breaks if you attack. (75s cooldown)",
            new String[]{
                    "Luck bonus",
                    "25% chance crops drop double at harvest",
                    "Fall damage reduced by 75%",
                    "Mobs notice you at shorter range",
            },
            new String[]{
                    "Max health 18 (9 hearts)",
                    "15% less melee damage",
            },
            "Small, lucky and hard to notice - weak in a straight fight",
            new String[]{}),
    TIEFLING("Tiefling", NamedTextColor.RED, Material.BLAZE_POWDER, "Inferno",
            "Ignite every enemy within 5 blocks. (75s cooldown)",
            new String[]{
                    "Fire damage halved",
                    "Night Vision in darkness",
                    "Hellish Rebuke: attackers may catch fire (20%)",
            },
            new String[]{
                    "Freezes twice as fast; double freeze damage",
                    "Healing potions work 25% worse",
            },
            "Hell-touched - fire-resistant and fiery, cursed by the cold",
            new String[]{}),
    MERFOLK("Merfolk", NamedTextColor.AQUA, Material.TRIDENT, "Tidal Surge",
            "Knock back and slow enemies within 6 blocks; resets your dry-out clock. (60s cooldown)",
            new String[]{
                    "Breathe underwater; Night Vision underwater",
                    "OCEAN: Dolphin's Grace swim speed, tridents +25%",
                    "RIVERS/LAKES: tridents +10%, immersion still resets dry-out",
                    "RAIN: pauses the dry-out clock, Speed I on land",
            },
            new String[]{
                    "DRY-OUT: after 5 minutes out of water, Weakness + Slowness until you get back in water",
            },
            "Child of the water - mighty in the ocean, withers on dry land",
            new String[]{
                    "Only real immersion resets the dry-out clock - rain never does",
                    "Tidal Surge also resets your dry-out clock in an emergency",
            }),
    DEMON("Demon", NamedTextColor.DARK_PURPLE, Material.MAGMA_CREAM, "Flame Leap",
            "Blink up to 10 blocks forward; arrival ignites the ground and nearby enemies. (60s cooldown)",
            new String[]{
                    "Fully immune to fire and lava",
                    "Strength I in the Nether",
                    "Melee hits set targets on fire",
            },
            new String[]{
                    "Water is acid: damage over time in water or rain",
                    "Slowness I in cold (snow/ice) biomes",
            },
            "Nether native immune to fire - water is acid to it",
            new String[]{
                    "Splash water bottles hurt too",
            }),
    AARAKOCRA("Aarakocra", NamedTextColor.GRAY, Material.FEATHER, "Dive Bomb",
            "While flying: your next melee hit within 3s deals double damage + heavy knockback. (45s cooldown)",
            new String[]{
                    "FLIGHT: take off and fly (creative-style)",
                    "Slow Falling when airborne - a fall never kills you",
            },
            new String[]{
                    "Max health 12 (6 hearts) - hollow bones",
                    "Flight burns hunger fast; grounded when starving",
                    "No flight in diamond or netherite armor",
                    "No flight in rain - wet wings",
                    "Weakness I below Y=20",
            },
            "Bird of the open sky - true flight on a fragile, hollow-boned frame",
            new String[]{
                    "Flight is creative-style: double-tap jump to take off and land",
            }),
    WEREWOLF("Werewolf", NamedTextColor.GOLD, Material.BONE, "Pack Howl",
            "Summon 2 wolves to fight for you for 30s. (90s cooldown)",
            new String[]{
                    "At night: Strength I, Speed I, Night Vision",
                    "Meat restores full hunger; the wolf shape is yours to take",
                    "Pack Howl: 2 wolves fight for you for 30s",
            },
            new String[]{
                    "Non-meat food restores half as much hunger",
                    "Hunger drains 50% faster at night",
                    "FULL MOON: forced into wolf form until dawn; no sleep that night",
            },
            "Moon-cursed hunter - the night strengthens it, and the full moon takes it",
            new String[]{
                    "Werewolf is a SUBRACE now - this row is the legacy/effective-race row only, never a standalone pick",
            }),
    TREANT("Treant", NamedTextColor.DARK_GREEN, Material.OAK_SAPLING, "Bloom",
            "Heal allies within 6 blocks for 4 HP and bonemeal-burst crops/plants around you. (75s cooldown)",
            new String[]{
                    "Photosynthesis: sunlight slowly refills hunger; hunger never drains in sunlight",
                    "Regeneration I while rained on",
                    "Verdant Presence: crops and plants within 8 blocks grow faster",
                    "Max health 22 (11 hearts)",
            },
            new String[]{
                    "Fire damage +50%, burns longer; axes deal +25% damage to you",
                    "Without sunlight (night, underground) hunger drains twice as fast",
            },
            "Walking tree - fed by sun and rain, and the garden grows around it",
            new String[]{});

    private final String displayName;
    private final NamedTextColor color;
    private final Material icon;
    private final String spellName;
    private final String spellDesc;
    private final String[] pros;
    private final String[] cons;
    private final String tagline;
    private final String[] notes;

    Race(String displayName, NamedTextColor color, Material icon, String spellName, String spellDesc,
         String[] pros, String[] cons, String tagline, String[] notes) {
        this.displayName = displayName;
        this.color = color;
        this.icon = icon;
        this.spellName = spellName;
        this.spellDesc = spellDesc;
        this.pros = pros;
        this.cons = cons;
        this.tagline = tagline;
        this.notes = notes;
    }

    public String getDisplayName() { return displayName; }
    public NamedTextColor getColor() { return color; }
    public Material getIcon() { return icon; }
    public String getSpellName() { return spellName; }
    public String getSpellDesc() { return spellDesc; }
    public String[] getPros() { return pros; }
    public String[] getCons() { return cons; }
    public String getTagline() { return tagline; }
    public String[] getNotes() { return notes; }

    public static Race fromName(String s) {
        if (s == null) return null;
        try {
            return Race.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The base races a player may pick. VAMPIRE and WEREWOLF are
     * deliberately absent: both are SUBRACES (see Subrace), never
     * standalone base-race picks. Their rows exist so the effective
     * race (Subrace Unity) has an enum name — the read ArgutusFactions'
     * composition/homeland hook consumes.
     */
    public static java.util.List<Race> selectableBases() {
        java.util.List<Race> out = new java.util.ArrayList<>();
        for (Race r : values()) {
            if (r != VAMPIRE && r != WEREWOLF) out.add(r);
        }
        return out;
    }
}
