package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class RaceManager {

    /** A consented turning in progress: who sired it, and when it takes hold. */
    public record PendingTurning(UUID sire, long completesAt) {}

    /** A turning offer waiting on the target's answer (runtime only). */
    public record TurningOffer(UUID sire, long expiresAt) {}

    /** One sire->progeny link. Cured is a STATUS in the record, never an erasure. */
    public static final class LineageEntry {
        public final UUID sire;
        public final long when;
        public boolean cured;
        /** Door 3: true when the feeder turned this victim BY ACCIDENT at a feeding. */
        public final boolean accidental;
        /** Door 4: true when the carrier turned THEMSELVES by the Rite of the First Night (sire = self). */
        public final boolean ritual;
        LineageEntry(UUID sire, long when, boolean cured) {
            this(sire, when, cured, false);
        }
        LineageEntry(UUID sire, long when, boolean cured, boolean accidental) {
            this(sire, when, cured, accidental, false);
        }
        LineageEntry(UUID sire, long when, boolean cured, boolean accidental, boolean ritual) {
            this.sire = sire; this.when = when; this.cured = cured; this.accidental = accidental;
            this.ritual = ritual;
        }
    }

    /** A Door 3 accidental onset in progress: the feeder, and when the sickness took root. */
    public record OnsetState(UUID sire, long startedAt) {}

    /** A race choice staged by /race select, applied by /race confirm. */
    public record StagedSelection(Race race, Subrace subrace) {}

    private final ArgutusRaces plugin;
    private final File dataFile;
    private YamlConfiguration data;

    private final Map<UUID, Race> races = new HashMap<>();
    private final Map<UUID, Boolean> kits = new HashMap<>();
    private final Map<UUID, Subrace> subraces = new HashMap<>();
    private final Map<UUID, Long> vampireSince = new HashMap<>();
    private final Map<UUID, Long> wardExpiry = new HashMap<>();
    private final Map<UUID, PendingTurning> pendingTurnings = new HashMap<>();
    private final Map<UUID, OnsetState> onsets = new HashMap<>();            // players, persisted
    private final Map<UUID, java.util.List<Long>> exposures = new HashMap<>(); // players, persisted
    private final Map<UUID, OnsetState> citizenOnsets = new HashMap<>();     // citizens, persisted
    private final Map<UUID, java.util.List<Long>> citizenExposures = new HashMap<>();
    private final Map<UUID, LineageEntry> lineage = new HashMap<>();
    private final Set<UUID> vampireHistory = new HashSet<>();   // ever carried VAMPIRE (persisted)
    private final Map<UUID, Integer> relapseStages = new HashMap<>(); // runtime cache of Faith's stage
    private final Set<UUID> pendingBaseChoice = new HashSet<>();
    private final Set<UUID> known = new HashSet<>();

    // Runtime-only state.
    private final Map<UUID, TurningOffer> offers = new HashMap<>();        // target -> offer
    private final Map<UUID, Long> sireCooldowns = new HashMap<>();          // sire -> ready at
    private final Map<UUID, StagedSelection> staged = new HashMap<>();
    private final Map<UUID, Long> sunSoftenUntil = new HashMap<>();         // failed-cure partial effect

    // Engine-managed potion effects (type -> amplifier) per player. Only effects
    // recorded here are ever removed by the plugin, so potions/beacons are safe.
    private final Map<UUID, Map<PotionEffectType, Integer>> managedEffects = new HashMap<>();

    // Fractional hunger-drain debt per player (positive = food points owed).
    private final Map<UUID, Double> drainDebt = new HashMap<>();

    // Mobs a vampire has attacked: mob UUID -> (vampire UUID -> expiry millis).
    private final Map<UUID, Map<UUID, Long>> provoked = new HashMap<>();

    private final NamespacedKey keyHealth;
    private final NamespacedKey keySpeed;
    private final NamespacedKey keyLuck;

    public RaceManager(ArgutusRaces plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "players.yml");
        this.keyHealth = new NamespacedKey(plugin, "health");
        this.keySpeed = new NamespacedKey(plugin, "speed");
        this.keyLuck = new NamespacedKey(plugin, "luck");
        load();
    }

    // ------------------------------------------------------------------ data

    public void load() {
        races.clear();
        kits.clear();
        subraces.clear();
        vampireSince.clear();
        wardExpiry.clear();
        pendingTurnings.clear();
        onsets.clear();
        exposures.clear();
        citizenOnsets.clear();
        citizenExposures.clear();
        lineage.clear();
        vampireHistory.clear();
        relapseStages.clear();
        pendingBaseChoice.clear();
        known.clear();
        if (!dataFile.exists()) {
            data = new YamlConfiguration();
            return;
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        if (data.isConfigurationSection("players")) {
            for (String key : data.getConfigurationSection("players").getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    known.add(uuid);
                    String base = "players." + key + ".";
                    Race race = Race.fromName(data.getString(base + "race"));
                    if (race != null) races.put(uuid, race);
                    kits.put(uuid, data.getBoolean(base + "kit", false));
                    Subrace sub = Subrace.fromName(data.getString(base + "subrace"));
                    if (sub != null) subraces.put(uuid, sub);
                    if (data.getBoolean(base + "vampire-history", false)) vampireHistory.add(uuid);
                    if (sub == Subrace.VAMPIRE) vampireHistory.add(uuid);
                    long since = data.getLong(base + "vampire-since", 0L);
                    if (since > 0) { vampireSince.put(uuid, since); vampireHistory.add(uuid); }
                    long ward = data.getLong(base + "ward-until", 0L);
                    if (ward > 0) wardExpiry.put(uuid, ward);
                    String sireRaw = data.getString(base + "turning-sire");
                    long completes = data.getLong(base + "turning-completes", 0L);
                    if (sireRaw != null && completes > 0) {
                        try {
                            pendingTurnings.put(uuid, new PendingTurning(UUID.fromString(sireRaw), completes));
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                    if (data.getBoolean(base + "base-choice-pending", false)) {
                        pendingBaseChoice.add(uuid);
                    }
                    String onsetSire = data.getString(base + "onset-sire");
                    long onsetStart = data.getLong(base + "onset-started", 0L);
                    if (onsetSire != null && onsetStart > 0) {
                        try {
                            onsets.put(uuid, new OnsetState(UUID.fromString(onsetSire), onsetStart));
                        } catch (IllegalArgumentException ignored) {
                        }
                    }
                    java.util.List<Long> exp = data.getLongList(base + "exposure-times");
                    if (exp != null && !exp.isEmpty()) exposures.put(uuid, new ArrayList<>(exp));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (data.isConfigurationSection("lineage")) {
            for (String key : data.getConfigurationSection("lineage").getKeys(false)) {
                try {
                    UUID progeny = UUID.fromString(key);
                    String base = "lineage." + key + ".";
                    UUID sire = UUID.fromString(data.getString(base + "sire", ""));
                    vampireHistory.add(progeny);
                    lineage.put(progeny, new LineageEntry(sire,
                            data.getLong(base + "when", 0L), data.getBoolean(base + "cured", false),
                            data.getBoolean(base + "accidental", false),
                            data.getBoolean(base + "ritual", false)));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        if (data.isConfigurationSection("citizen-onsets")) {
            for (String key : data.getConfigurationSection("citizen-onsets").getKeys(false)) {
                try {
                    UUID cid = UUID.fromString(key);
                    String base = "citizen-onsets." + key + ".";
                    String sireRaw = data.getString(base + "sire");
                    long started = data.getLong(base + "started", 0L);
                    if (sireRaw != null && started > 0) {
                        citizenOnsets.put(cid, new OnsetState(UUID.fromString(sireRaw), started));
                    }
                    java.util.List<Long> exp = data.getLongList(base + "exposure-times");
                    if (exp != null && !exp.isEmpty()) citizenExposures.put(cid, new ArrayList<>(exp));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        migrateLegacyVampires();
    }

    /**
     * The subrace migration (SPEC, settled 2026-11-27): the old standalone
     * VAMPIRE race becomes base race + Vampire subrace. Tyler's record is
     * settled law (TREANT + Vampire = the Cursed Treant); every other holder
     * keeps the subrace and owes a one-time base-race choice at first login.
     * Runs once — migrated records no longer read race=VAMPIRE.
     */
    private void migrateLegacyVampires() {
        boolean changed = false;
        for (UUID uuid : new ArrayList<>(races.keySet())) {
            if (races.get(uuid) != Race.VAMPIRE) continue;
            switch (SubraceLogic.migrationFor(uuid.toString(), "VAMPIRE")) {
                case TYLER_CURSED_TREANT -> {
                    races.put(uuid, Race.TREANT);
                    subraces.put(uuid, Subrace.VAMPIRE);
                    vampireSince.putIfAbsent(uuid, System.currentTimeMillis());
                    vampireHistory.add(uuid);
                    plugin.getLogger().info("Subrace migration: " + uuid
                            + " VAMPIRE -> TREANT + Vampire subrace (the Cursed Treant, settled).");
                    changed = true;
                }
                case PROMPT_BASE_CHOICE -> {
                    races.remove(uuid);
                    subraces.put(uuid, Subrace.VAMPIRE);
                    vampireSince.putIfAbsent(uuid, System.currentTimeMillis());
                    vampireHistory.add(uuid);
                    pendingBaseChoice.add(uuid);
                    plugin.getLogger().info("Subrace migration: " + uuid
                            + " keeps the Vampire subrace and owes a base-race choice at login.");
                    changed = true;
                }
                case NONE -> {
                }
            }
        }
        if (changed) save();
    }

    public void save() {
        for (UUID uuid : known) {
            String base = "players." + uuid + ".";
            Race race = races.get(uuid);
            data.set(base + "race", race == null ? null : race.name());
            data.set(base + "kit", kits.getOrDefault(uuid, false));
            Subrace sub = subraces.get(uuid);
            data.set(base + "subrace", sub == null ? null : sub.name());
            data.set(base + "vampire-history", vampireHistory.contains(uuid) ? true : null);
            data.set(base + "vampire-since", vampireSince.getOrDefault(uuid, 0L) > 0
                    ? vampireSince.get(uuid) : null);
            data.set(base + "ward-until", wardExpiry.getOrDefault(uuid, 0L) > 0
                    ? wardExpiry.get(uuid) : null);
            PendingTurning turning = pendingTurnings.get(uuid);
            data.set(base + "turning-sire", turning == null ? null : turning.sire().toString());
            data.set(base + "turning-completes", turning == null ? null : turning.completesAt());
            data.set(base + "base-choice-pending", pendingBaseChoice.contains(uuid) ? true : null);
            OnsetState onset = onsets.get(uuid);
            data.set(base + "onset-sire", onset == null ? null : onset.sire().toString());
            data.set(base + "onset-started", onset == null ? null : onset.startedAt());
            java.util.List<Long> exp = exposures.get(uuid);
            data.set(base + "exposure-times", exp == null || exp.isEmpty() ? null : new ArrayList<>(exp));
        }
        data.set("citizen-onsets", null);
        java.util.Set<UUID> citizenKeys = new HashSet<>();
        citizenKeys.addAll(citizenOnsets.keySet());
        citizenKeys.addAll(citizenExposures.keySet());
        for (UUID cid : citizenKeys) {
            String base = "citizen-onsets." + cid + ".";
            OnsetState onset = citizenOnsets.get(cid);
            if (onset != null) {
                data.set(base + "sire", onset.sire().toString());
                data.set(base + "started", onset.startedAt());
            }
            java.util.List<Long> exp = citizenExposures.get(cid);
            if (exp != null && !exp.isEmpty()) data.set(base + "exposure-times", new ArrayList<>(exp));
        }
        data.set("lineage", null);
        for (Map.Entry<UUID, LineageEntry> e : lineage.entrySet()) {
            String base = "lineage." + e.getKey() + ".";
            data.set(base + "sire", e.getValue().sire.toString());
            data.set(base + "when", e.getValue().when);
            data.set(base + "cured", e.getValue().cured);
            data.set(base + "accidental", e.getValue().accidental ? true : null);
            data.set(base + "ritual", e.getValue().ritual ? true : null);
        }
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save players.yml: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ base races

    public Race getRace(UUID uuid) {
        return races.get(uuid);
    }

    public Race getRace(Player player) {
        return races.get(player.getUniqueId());
    }

    public boolean hasRace(Player player) {
        return races.containsKey(player.getUniqueId());
    }

    public void setRace(Player player, Race race, boolean giveKitIfFirst) {
        setRace(player, race, null, giveKitIfFirst);
    }

    public void setRace(Player player, Race race, Subrace subrace, boolean giveKitIfFirst) {
        UUID uuid = player.getUniqueId();
        known.add(uuid);
        races.put(uuid, race);
        pendingBaseChoice.remove(uuid);
        staged.remove(uuid);
        if (subrace != null) {
            boolean newlyCarried = subraces.get(uuid) != subrace;
            subraces.put(uuid, subrace);
            if (subrace == Subrace.VAMPIRE) vampireHistory.add(uuid);
            if (newlyCarried) vampireSince.put(uuid, System.currentTimeMillis());
            if (subrace == Subrace.VAMPIRE) {
                Bukkit.getPluginManager().callEvent(new SubraceGrantedEvent(
                        uuid, subrace, SubraceLogic.GrantSource.SELECTION, null));
            }
        }
        clearManagedEffects(player);
        applyAttributes(player);
        updateTabPrefix(player);
        if (giveKitIfFirst && !kits.getOrDefault(uuid, false)) {
            giveKit(player, race);
            kits.put(uuid, true);
        }
        save();
    }

    /** Removes all race state for a player object going away (quit). */
    public void handleQuit(Player player) {
        managedEffects.remove(player.getUniqueId());
        drainDebt.remove(player.getUniqueId());
        offers.remove(player.getUniqueId());
        staged.remove(player.getUniqueId());
        relapseStages.remove(player.getUniqueId());
    }

    // --------------------------------------------------------------- subrace

    public Subrace getSubrace(UUID uuid) {
        return subraces.get(uuid);
    }

    public boolean isVampire(UUID uuid) {
        return subraces.get(uuid) == Subrace.VAMPIRE || races.get(uuid) == Race.VAMPIRE;
    }

    public boolean isVampire(Player player) {
        return isVampire(player.getUniqueId());
    }

    /**
     * SUBRACE UNITY: the one effective-race function every ethnostate-facing
     * consumer reads (Factions composition/homeland via its hook, NPC
     * migration, recruitment). VAMPIRE when the subrace is carried, else the
     * base race; null when the player has no base race yet.
     */
    public Race getEffectiveRace(UUID uuid) {
        String id = SubraceLogic.effectiveRaceId(
                races.get(uuid) == null ? null : races.get(uuid).name(),
                subraces.get(uuid) == null ? null : subraces.get(uuid).name());
        return id == null ? null : Race.fromName(id);
    }

    public String effectiveRaceId(UUID uuid) {
        Race r = getEffectiveRace(uuid);
        return r == null ? null : r.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** Bespoke variant id ("CURSED_TREANT"/"BLOOD_DEMON") or null. */
    public String variantOf(UUID uuid) {
        Race base = races.get(uuid);
        Subrace sub = subraces.get(uuid);
        if (base == null || sub == null) return null;
        return SubraceLogic.bespokeVariant(base.name(), sub.name());
    }

    public boolean isBloodDemon(UUID uuid) {
        return "BLOOD_DEMON".equals(variantOf(uuid));
    }

    public boolean isCursedTreant(UUID uuid) {
        return "CURSED_TREANT".equals(variantOf(uuid));
    }

    /** Player-facing identity: "Cursed Treant", "Dwarf-Vampire", "Dwarf". */
    public String displayNameOf(UUID uuid) {
        Race base = races.get(uuid);
        Subrace sub = subraces.get(uuid);
        if (base == null) {
            return sub != null ? sub.getDisplayName() : "None";
        }
        return SubraceLogic.displayName(base.getDisplayName(),
                sub == null ? null : sub.getDisplayName(), variantOf(uuid));
    }

    public NamedTextColor colorOf(UUID uuid) {
        if (isVampire(uuid)) return Subrace.VAMPIRE.getColor();
        Race base = races.get(uuid);
        return base == null ? NamedTextColor.WHITE : base.getColor();
    }

    /** The signature active currently holding the slot (subrace wins). */
    public String spellNameOf(UUID uuid) {
        Race base = races.get(uuid);
        Subrace sub = subraces.get(uuid);
        if (base == null) return sub != null ? sub.getSignatureSpellName() : "";
        return SubraceLogic.signatureSpellName(base.getSpellName(),
                sub == null ? null : sub.name(),
                sub == null ? null : sub.getSignatureSpellName());
    }

    public long vampireSinceMillis(UUID uuid) {
        return isVampire(uuid) ? vampireSince.getOrDefault(uuid, 0L) : 0L;
    }

    public boolean hasPendingBaseChoice(UUID uuid) {
        return pendingBaseChoice.contains(uuid);
    }

    // ------------------------------------------------------------ grant/cure

    /**
     * THE grant door. Every subrace grant in the game flows through here,
     * tagged with its GrantSource — the complete list of doors lives in
     * SubraceLogic.GrantSource, and there is no passive-spread value in it.
     */
    public boolean grantSubrace(UUID uuid, Subrace subrace, SubraceLogic.GrantSource source, UUID sire) {
        return grantSubrace(uuid, subrace, source, sire, false);
    }

    /**
     * The grant door, with the lineage markers. An ACCIDENTAL grant
     * records the feeder as sire with accidental=true — the record tells
     * the truth even when the sire cannot (the feeder is never notified
     * by the accidental path; see RaceListener). A RITUAL grant (Door 4)
     * records the seeker as their OWN sire with ritual=true — nobody
     * turned them; they turned themselves.
     */
    public boolean grantSubrace(UUID uuid, Subrace subrace, SubraceLogic.GrantSource source, UUID sire,
                                boolean accidental) {
        if (subrace == null || subraces.containsKey(uuid)) return false;
        known.add(uuid);
        subraces.put(uuid, subrace);
        if (subrace == Subrace.VAMPIRE) {
            vampireHistory.add(uuid);
            vampireSince.put(uuid, System.currentTimeMillis());
            if (sire != null) {
                lineage.put(uuid, new LineageEntry(sire, System.currentTimeMillis(), false, accidental,
                        SubraceLogic.ritualLineage(source)));
            }
        }
        pendingTurnings.remove(uuid);
        onsets.remove(uuid);
        save();
        Bukkit.getPluginManager().callEvent(new SubraceGrantedEvent(uuid, subrace, source, sire));
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            clearManagedEffects(online);
            applyAttributes(online);
            updateTabPrefix(online);
        }
        return true;
    }

    /**
     * The pluggable grant hook: external systems (the hybrid's Vampirism mod
     * among them) request a grant through here. Spec/wiring only — no mod
     * bridge is built into this plugin.
     */
    public boolean grantSubraceFromHook(UUID uuid, String subraceName) {
        Subrace sub = Subrace.fromName(subraceName);
        if (sub == null) return false;
        return grantSubrace(uuid, sub, SubraceLogic.GrantSource.MOD_HOOK, null);
    }

    /**
     * Removes the Vampire subrace (the faith rite in ArgutusFaith calls this
     * after its own checks; /race cure is the admin route). The thrall is
     * dismissed as RELEASED, the base race's signature active returns with
     * the slot, and the sire line keeps the record — cured is a status, not
     * an erasure. RECONCILED WITH R49 (FAITH-SPEC F13.7): the cure is
     * PROVISIONAL until the confirmation pilgrimage confirms it — an
     * unconfirmed cure can relapse in stages and restore the subrace.
     * Nothing in Races may call a cure final; Faith owns the
     * cured-unconfirmed / confirmed / relapse state, this method is only
     * the subrace lift the rite (and, on full relapse, Faith's re-grant)
     * drives. Also clears a Door 3 onset in progress: a fresh infection
     * cured inside its onset window never completes. Returns false when
     * the player carries neither the subrace nor an onset.
     */
    public boolean cureVampire(UUID uuid) {
        boolean hadOnset = onsets.remove(uuid) != null;
        if (hadOnset) exposures.remove(uuid);
        if (subraces.get(uuid) != Subrace.VAMPIRE) {
            if (hadOnset) { save(); return true; }
            return false;
        }
        subraces.remove(uuid);
        relapseStages.remove(uuid);
        vampireSince.remove(uuid);
        wardExpiry.remove(uuid);
        sunSoftenUntil.remove(uuid);
        LineageEntry entry = lineage.get(uuid);
        if (entry != null) entry.cured = true;
        plugin.getSpellManager().releaseThrall(uuid);
        save();
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            clearManagedEffects(online);
            applyAttributes(online);
            updateTabPrefix(online);
        }
        return true;
    }

    // ------------------------------------------- relapse restore (1.4.1, \u00a7F13.7 R49)

    /** Ever carried the VAMPIRE subrace (lineage counts: a sire-line record IS vampire history). */
    public boolean hasVampireHistory(UUID uuid) {
        return uuid != null && (vampireHistory.contains(uuid) || lineage.containsKey(uuid));
    }

    /**
     * FULL RELAPSE restore \u2014 THE seam ArgutusFaith calls reflectively at
     * \u00a7F13.7 stage 4 (exact signature: public boolean restoreVampire(UUID)).
     * Restores the VAMPIRE subrace through the SAME one grant door as every
     * other grant, source RELAPSE. Bespoke variants re-apply automatically:
     * the variant is a pure function of (base race, subrace), so a cured
     * TREANT reads CURSED_TREANT and a cured DEMON reads BLOOD_DEMON again
     * the moment the subrace lands (variantOf / displayNameOf / the engine's
     * variant sheets all key off it). Idempotent: already a vampire = no-op
     * success. No vampire history (never turned/cured): refuses cleanly,
     * returns false, no state change \u2014 relapse only restores what the cure
     * provisionally lifted. The sire line is un-cured, never erased.
     */
    public boolean restoreVampire(UUID uuid) {
        if (uuid == null) return false;
        switch (SubraceLogic.restoreDecision(isVampire(uuid), hasVampireHistory(uuid))) {
            case ALREADY_VAMPIRE -> { return true; }
            case NO_HISTORY -> { return false; }
            case RESTORE -> { }
        }
        if (!grantSubrace(uuid, Subrace.VAMPIRE, SubraceLogic.GrantSource.RELAPSE, null)) return false;
        LineageEntry entry = lineage.get(uuid);
        if (entry != null && entry.cured) { entry.cured = false; save(); }
        relapseStages.remove(uuid);
        return true;
    }

    /** Faith's current relapse stage for this player, as last polled (0 = none / not relapsing). */
    public int relapseStageOf(UUID uuid) {
        return relapseStages.getOrDefault(uuid, 0);
    }

    /** Engine poll entry: records Faith's stage read (clamped); stage <= 0 clears the cache. */
    public void updateRelapseStage(UUID uuid, int stage) {
        int s = SubraceLogic.clampRelapseStage(stage);
        if (s <= 0) relapseStages.remove(uuid); else relapseStages.put(uuid, s);
    }

    public boolean relapseNightPackage(UUID uuid) { return SubraceLogic.relapseNightPackage(relapseStageOf(uuid)); }
    public boolean relapseFeeding(UUID uuid) { return SubraceLogic.relapseFeeding(relapseStageOf(uuid)); }
    public boolean relapseSunAxis(UUID uuid) { return SubraceLogic.relapseSunAxis(relapseStageOf(uuid)); }
    public boolean relapseSleepPhantom(UUID uuid) { return SubraceLogic.relapseSleepPhantom(relapseStageOf(uuid)); }

    /** Failed cathedral rite: the sunlight axis softens for a time (never worse). */
    public void noteFailedCure(UUID uuid) {
        long minutes = plugin.getConfig().getLong("subrace.cure.sun-soften-minutes", 60L);
        sunSoftenUntil.put(uuid, System.currentTimeMillis() + minutes * 60_000L);
    }

    public boolean sunSoftened(UUID uuid) {
        return sunSoftenUntil.getOrDefault(uuid, 0L) > System.currentTimeMillis();
    }

    public double sunDamageFactor(UUID uuid) {
        return sunSoftened(uuid)
                ? plugin.getConfig().getDouble("subrace.cure.sun-soften-factor", 0.5) : 1.0;
    }

    // --------------------------------------------------------------- lineage

    public UUID sireOf(UUID uuid) {
        LineageEntry e = lineage.get(uuid);
        return e == null ? null : e.sire;
    }

    public LineageEntry lineageOf(UUID uuid) {
        return lineage.get(uuid);
    }

    public int progenyCount(UUID sire) {
        int n = 0;
        for (Map.Entry<UUID, LineageEntry> entry : lineage.entrySet()) {
            // A self-sire link (Door 4 ritual) is not progeny: nobody sires themselves.
            if (entry.getValue().sire.equals(sire) && !entry.getKey().equals(sire)) n++;
        }
        return n;
    }

    // --------------------------------------------------------------- turning

    public void createOffer(UUID target, UUID sire, long expiresAt) {
        offers.put(target, new TurningOffer(sire, expiresAt));
    }

    public TurningOffer offerOf(UUID target) {
        TurningOffer offer = offers.get(target);
        if (offer != null && offer.expiresAt() <= System.currentTimeMillis()) {
            offers.remove(target);
            return null;
        }
        return offer;
    }

    public void clearOffer(UUID target) {
        offers.remove(target);
    }

    public boolean sireOnCooldown(UUID sire) {
        return sireCooldowns.getOrDefault(sire, 0L) > System.currentTimeMillis();
    }

    public long sireCooldownRemainingSeconds(UUID sire) {
        long left = sireCooldowns.getOrDefault(sire, 0L) - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    public void stampSireCooldown(UUID sire) {
        long secs = plugin.getConfig().getLong("subrace.turning.cooldown-seconds", 300L);
        sireCooldowns.put(sire, System.currentTimeMillis() + secs * 1000L);
    }

    public void beginTurning(UUID target, UUID sire, long completesAt) {
        pendingTurnings.put(target, new PendingTurning(sire, completesAt));
        save();
    }

    public PendingTurning pendingTurningOf(UUID uuid) {
        return pendingTurnings.get(uuid);
    }

    /**
     * Completes every due turning (called on the engine tick and at login).
     * The subrace takes hold through the single grant door, source TURNING.
     */
    public List<UUID> completeDueTurnings() {
        long now = System.currentTimeMillis();
        List<UUID> done = new ArrayList<>();
        for (Map.Entry<UUID, PendingTurning> e : new ArrayList<>(pendingTurnings.entrySet())) {
            if (SubraceLogic.turningComplete(now, e.getValue().completesAt())) {
                pendingTurnings.remove(e.getKey());
                if (grantSubrace(e.getKey(), Subrace.VAMPIRE,
                        SubraceLogic.GrantSource.TURNING, e.getValue().sire())) {
                    done.add(e.getKey());
                }
            }
        }
        return done;
    }

    // ------------------------------------------ door 3: exposure + onset

    private long accidentalWindowMillis() {
        return plugin.getConfig().getLong("subrace.accidental-window-days", 7L) * 86_400_000L;
    }

    public int onsetStagesCfg() {
        return Math.max(1, plugin.getConfig().getInt("subrace.onset-stages", 3));
    }

    public long onsetStageMillisCfg() {
        return Math.max(1L, plugin.getConfig().getLong("subrace.onset-stage-days", 1L)) * 86_400_000L;
    }

    /** Prior feedings this victim suffered inside the rolling window (BEFORE the next one). */
    public int exposureCount(UUID victim) {
        return SubraceLogic.countFeedingsInWindow(exposures.get(victim),
                System.currentTimeMillis(), accidentalWindowMillis());
    }

    public int citizenExposureCount(UUID citizenId) {
        return SubraceLogic.countFeedingsInWindow(citizenExposures.get(citizenId),
                System.currentTimeMillis(), accidentalWindowMillis());
    }

    /** Records one suffered feeding (player victim), pruning out-of-window stamps. */
    public void recordExposure(UUID victim, long whenMillis) {
        java.util.List<Long> list = exposures.computeIfAbsent(victim, k -> new ArrayList<>());
        list.add(whenMillis);
        long cutoff = whenMillis - accidentalWindowMillis();
        list.removeIf(ts -> ts <= cutoff);
        known.add(victim);
        save();
    }

    public void recordCitizenExposure(UUID citizenId, long whenMillis) {
        java.util.List<Long> list = citizenExposures.computeIfAbsent(citizenId, k -> new ArrayList<>());
        list.add(whenMillis);
        long cutoff = whenMillis - accidentalWindowMillis();
        list.removeIf(ts -> ts <= cutoff);
        save();
    }

    /** Begins a staged accidental onset (no-op if already vampire / already in onset). */
    public boolean beginOnset(UUID victim, UUID sire) {
        if (isVampire(victim) || onsets.containsKey(victim)) return false;
        onsets.put(victim, new OnsetState(sire, System.currentTimeMillis()));
        known.add(victim);
        save();
        return true;
    }

    public boolean beginCitizenOnset(UUID citizenId, UUID sire) {
        if (citizenOnsets.containsKey(citizenId)) return false;
        citizenOnsets.put(citizenId, new OnsetState(sire, System.currentTimeMillis()));
        save();
        return true;
    }

    public OnsetState onsetOf(UUID uuid) { return onsets.get(uuid); }
    public OnsetState citizenOnsetOf(UUID citizenId) { return citizenOnsets.get(citizenId); }

    /** Stages completed so far (0..stages) for display; -1 when no onset runs. */
    public int onsetStageOf(UUID uuid) {
        OnsetState o = onsets.get(uuid);
        if (o == null) return -1;
        return SubraceLogic.onsetStage(o.startedAt(), System.currentTimeMillis(),
                onsetStagesCfg(), onsetStageMillisCfg());
    }

    /** Death during onset cancels it: turning requires surviving (Door 3 survival rule). */
    public void cancelOnsetOnDeath(UUID victim) {
        if (onsets.remove(victim) != null) save();
    }

    public void cancelCitizenOnset(UUID citizenId) {
        if (citizenOnsets.remove(citizenId) != null) save();
    }

    /**
     * Completes every due PLAYER onset (engine tick + login). Completion
     * flips SUBRACE UNITY: the grant flows through the one grant door with
     * source ACCIDENTAL_FEEDING and the ACCIDENTAL lineage marker.
     */
    public List<UUID> completeDueOnsets() {
        long now = System.currentTimeMillis();
        List<UUID> done = new ArrayList<>();
        for (Map.Entry<UUID, OnsetState> e : new ArrayList<>(onsets.entrySet())) {
            if (SubraceLogic.onsetComplete(e.getValue().startedAt(), now, onsetStagesCfg(), onsetStageMillisCfg())) {
                onsets.remove(e.getKey());
                exposures.remove(e.getKey());
                if (grantSubrace(e.getKey(), Subrace.VAMPIRE,
                        SubraceLogic.GrantSource.ACCIDENTAL_FEEDING, e.getValue().sire(), true)) {
                    done.add(e.getKey());
                }
            }
        }
        return done;
    }

    /** Citizen onsets due for completion; the caller applies the NPCs subrace write. */
    public List<Map.Entry<UUID, OnsetState>> dueCitizenOnsets() {
        long now = System.currentTimeMillis();
        List<Map.Entry<UUID, OnsetState>> due = new ArrayList<>();
        for (Map.Entry<UUID, OnsetState> e : citizenOnsets.entrySet()) {
            if (SubraceLogic.onsetComplete(e.getValue().startedAt(), now, onsetStagesCfg(), onsetStageMillisCfg())) {
                due.add(Map.entry(e.getKey(), e.getValue()));
            }
        }
        return due;
    }

    public void completeCitizenOnset(UUID citizenId) {
        citizenOnsets.remove(citizenId);
        citizenExposures.remove(citizenId);
        save();
    }

    // ------------------------------------------------------------ blood-ward

    /** A blood drink takes hold: the Blood Demon's water tolerance starts now. */
    public void grantWard(UUID uuid) {
        long minutes = plugin.getConfig().getLong("blood-demon.ward-minutes", 5L);
        wardExpiry.put(uuid, SubraceLogic.wardExpiry(System.currentTimeMillis(), minutes));
        save();
    }

    public boolean isWarded(UUID uuid) {
        return SubraceLogic.wardActive(System.currentTimeMillis(), wardExpiry.getOrDefault(uuid, 0L));
    }

    public long wardRemainingSeconds(UUID uuid) {
        long left = wardExpiry.getOrDefault(uuid, 0L) - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    public long wardExpiryOf(UUID uuid) {
        return wardExpiry.getOrDefault(uuid, 0L);
    }

    // ------------------------------------------------------- staged selection

    public void stageSelection(UUID uuid, StagedSelection selection) {
        staged.put(uuid, selection);
    }

    public StagedSelection stagedOf(UUID uuid) {
        return staged.get(uuid);
    }

    public void clearStaged(UUID uuid) {
        staged.remove(uuid);
    }

    // ------------------------------------------------------------- attributes

    private void removeModifier(Player player, Attribute attribute, NamespacedKey key) {
        AttributeInstance inst = player.getAttribute(attribute);
        if (inst == null) return;
        Iterator<AttributeModifier> it = inst.getModifiers().iterator();
        while (it.hasNext()) {
            AttributeModifier mod = it.next();
            if (mod.getKey().equals(key)) {
                inst.removeModifier(mod);
            }
        }
    }

    private void addModifier(Player player, Attribute attribute, NamespacedKey key, double amount,
                             AttributeModifier.Operation op) {
        AttributeInstance inst = player.getAttribute(attribute);
        if (inst == null) return;
        inst.addModifier(new AttributeModifier(key, amount, op, EquipmentSlotGroup.ANY));
    }

    public void applyAttributes(Player player) {
        Race race = getRace(player);
        removeModifier(player, Attribute.GENERIC_MAX_HEALTH, keyHealth);
        removeModifier(player, Attribute.GENERIC_MOVEMENT_SPEED, keySpeed);
        removeModifier(player, Attribute.GENERIC_LUCK, keyLuck);

        if (race != null) {
            var cfg = plugin.getConfig();
            double health = switch (race) {
                case ELF -> cfg.getDouble("attributes.elf-health", -2);
                case DWARF -> cfg.getDouble("attributes.dwarf-health", 4);
                case ORC -> cfg.getDouble("attributes.orc-health", 6);
                case HALFLING -> cfg.getDouble("attributes.halfling-health", -2);
                case AARAKOCRA -> cfg.getDouble("attributes.aarakocra-health", -8);
                case TREANT -> cfg.getDouble("attributes.treant-health", 2);
                default -> 0;
            };
            if (health != 0) {
                addModifier(player, Attribute.GENERIC_MAX_HEALTH, keyHealth, health, AttributeModifier.Operation.ADD_NUMBER);
            }
            // MOVEMENT-SPEED CAP (SPEC design default, audit E8): the total
            // speed modifier THIS plugin applies through its attribute write
            // is clamped to the configured ceiling. Factions' homeland scalar
            // and vanilla potion Speed compose outside this write and are
            // not bound by it (see SpeedCap).
            Double speedModifier = null;
            if (race == Race.ELF) {
                speedModifier = cfg.getDouble("attributes.elf-speed-multiplier", 0.10);
            } else if (race == Race.DWARF) {
                speedModifier = cfg.getDouble("attributes.dwarf-speed-multiplier", -0.08);
            }
            if (speedModifier != null) {
                addModifier(player, Attribute.GENERIC_MOVEMENT_SPEED, keySpeed,
                        SpeedCap.clampRacesSpeedModifier(speedModifier,
                                cfg.getDouble("attributes.movement-speed-cap", 0.10)),
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            }
            if (race == Race.HALFLING) {
                addModifier(player, Attribute.GENERIC_LUCK, keyLuck,
                        cfg.getDouble("attributes.halfling-luck", 1.0),
                        AttributeModifier.Operation.ADD_NUMBER);
            }
        }

        AttributeInstance maxHealth = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealth != null && player.getHealth() > maxHealth.getValue()) {
            player.setHealth(maxHealth.getValue());
        }

        // Flight permission is (re)granted/removed here; the engine gates it per-tick.
        if (player.getGameMode() == org.bukkit.GameMode.SURVIVAL
                || player.getGameMode() == org.bukkit.GameMode.ADVENTURE) {
            if (race == Race.AARAKOCRA) {
                player.setAllowFlight(true);
            } else {
                if (player.getAllowFlight()) player.setAllowFlight(false);
                if (player.isFlying()) player.setFlying(false);
            }
        }
    }

    // --------------------------------------------------------- managed effects

    /**
     * Reconciles the player's engine-managed effects with the desired set.
     * Only effects this plugin applied (and recorded) are ever removed.
     */
    public void reconcileEffects(Player player, Map<PotionEffectType, Integer> desired) {
        Map<PotionEffectType, Integer> current =
                managedEffects.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());

        Iterator<Map.Entry<PotionEffectType, Integer>> it = current.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<PotionEffectType, Integer> e = it.next();
            if (!desired.containsKey(e.getKey())) {
                player.removePotionEffect(e.getKey());
                it.remove();
            }
        }
        for (Map.Entry<PotionEffectType, Integer> e : desired.entrySet()) {
            PotionEffect existing = player.getPotionEffect(e.getKey());
            Integer recorded = current.get(e.getKey());
            boolean needApply = existing == null
                    || recorded == null
                    || recorded.intValue() != e.getValue().intValue()
                    || existing.getDuration() < 20 * 30;
            if (needApply) {
                player.addPotionEffect(new PotionEffect(e.getKey(), 20 * 60 * 30, e.getValue(), false, false, false));
                current.put(e.getKey(), e.getValue());
            }
        }
    }

    public void clearManagedEffects(Player player) {
        Map<PotionEffectType, Integer> current = managedEffects.remove(player.getUniqueId());
        if (current != null) {
            for (PotionEffectType type : current.keySet()) {
                player.removePotionEffect(type);
            }
        }
    }

    // ------------------------------------------------------------ hunger debt

    public double addDrainDebt(UUID uuid, double amount) {
        double debt = drainDebt.getOrDefault(uuid, 0.0) + amount;
        drainDebt.put(uuid, debt);
        return debt;
    }

    public void setDrainDebt(UUID uuid, double amount) {
        drainDebt.put(uuid, amount);
    }

    // --------------------------------------------------------------- provoked

    public void markProvoked(UUID mob, UUID vampire, long expiryMillis) {
        provoked.computeIfAbsent(mob, k -> new HashMap<>()).put(vampire, expiryMillis);
    }

    public boolean wasProvokedBy(UUID mob, UUID vampire) {
        Map<UUID, Long> byMob = provoked.get(mob);
        if (byMob == null) return false;
        Long expiry = byMob.get(vampire);
        return expiry != null && expiry > System.currentTimeMillis();
    }

    public void cleanupProvoked() {
        long now = System.currentTimeMillis();
        provoked.values().forEach(m -> m.values().removeIf(exp -> exp <= now));
        provoked.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    // ------------------------------------------------------------------ kits

    private ItemStack blackLeather(Material piece) {
        ItemStack item = new ItemStack(piece);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(Color.BLACK);
            item.setItemMeta(meta);
        }
        return item;
    }

    public void giveKit(Player player, Race race) {
        var inv = player.getInventory();
        switch (race) {
            case HUMAN -> {
                inv.addItem(new ItemStack(Material.BREAD, 8), new ItemStack(Material.TORCH, 16));
            }
            case ELF -> {
                inv.addItem(new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 32));
            }
            case DWARF -> inv.addItem(new ItemStack(Material.IRON_PICKAXE));
            case ORC -> {
                inv.addItem(new ItemStack(Material.STONE_AXE),
                        new ItemStack(Material.LEATHER_HELMET), new ItemStack(Material.LEATHER_CHESTPLATE),
                        new ItemStack(Material.LEATHER_LEGGINGS), new ItemStack(Material.LEATHER_BOOTS));
            }
            case HALFLING -> inv.addItem(new ItemStack(Material.BREAD, 8), new ItemStack(Material.SHEARS));
            case VAMPIRE -> {
                inv.addItem(blackLeather(Material.LEATHER_HELMET), blackLeather(Material.LEATHER_CHESTPLATE),
                        blackLeather(Material.LEATHER_LEGGINGS), blackLeather(Material.LEATHER_BOOTS));
            }
            case TIEFLING -> inv.addItem(new ItemStack(Material.FLINT_AND_STEEL));
            case MERFOLK -> inv.addItem(new ItemStack(Material.BUCKET), new ItemStack(Material.FISHING_ROD));
            case DEMON -> inv.addItem(new ItemStack(Material.GOLDEN_SWORD));
            case AARAKOCRA -> {
                ItemStack boots = new ItemStack(Material.LEATHER_BOOTS);
                var meta = boots.getItemMeta();
                if (meta != null) {
                    meta.addEnchant(Enchantment.FEATHER_FALLING, 4, true);
                    boots.setItemMeta(meta);
                }
                inv.addItem(boots);
            }
            case TREANT -> inv.addItem(new ItemStack(Material.OAK_SAPLING, 4), new ItemStack(Material.BONE_MEAL, 8));
        }
    }

    // ---------------------------------------------------------------- prefix

    public void updateTabPrefix(Player player) {
        Race race = getRace(player);
        if (race == null && getSubrace(player.getUniqueId()) == null) {
            player.playerListName(Component.text(player.getName()));
        } else {
            player.playerListName(
                    Component.text("[" + displayNameOf(player.getUniqueId()) + "] ", colorOf(player.getUniqueId()))
                            .append(Component.text(player.getName(), NamedTextColor.WHITE)));
        }
    }

    public void refreshAllOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyAttributes(p);
            updateTabPrefix(p);
        }
    }
}
