package com.argutus.races;

import com.argutus.races.hook.FaithHook;
import com.argutus.races.hook.NpcsHook;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The state hub: every player's race, subrace, lineage, turning, onset,
 * exposure and ward state lives here, in per-player maps backed by
 * RaceStore's per-player files (SPEC "STORAGE REBUILD", 1.4.5).
 *
 * SPEC anchors: the permanence rule and the sire gate (one home each,
 * below), the grant door (every subrace grant flows through
 * {@link #grantSubrace}), the relapse restore seam (FAITH-SPEC §F13.7),
 * and SUBRACE UNITY ({@link #getEffectiveRace}).
 */
public class RaceManager {

    /** A consented turning in progress: who sired it, when it takes hold, and which curse it grants (1.4.23). */
    public record PendingTurning(UUID sire, long completesAt, Subrace subrace) {
        public PendingTurning(UUID sire, long completesAt) { this(sire, completesAt, Subrace.VAMPIRE); }
        public Subrace subraceOrVampire() { return subrace == null ? Subrace.VAMPIRE : subrace; }
    }

    /**
     * A turning offer waiting on the target's answer (runtime only).
     * The id is a per-instance sequence number (1.4.11, NEW-1): two
     * offers from the same sire are different offers, and the turning
     * prompt's close-decline is keyed to the instance it presented —
     * never to the sire alone.
     */
    public record TurningOffer(UUID sire, long expiresAt, long id, Subrace subrace) {
        public TurningOffer(UUID sire, long expiresAt, long id) { this(sire, expiresAt, id, Subrace.VAMPIRE); }
        public Subrace subraceOrVampire() { return subrace == null ? Subrace.VAMPIRE : subrace; }
    }

    /** One sire->progeny link. Cured is a STATUS in the record, never an erasure. */
    public static final class LineageEntry {
        public final UUID sire;
        public final long when;
        public boolean cured;
        /** Door 3: true when the feeder turned this victim BY ACCIDENT at a feeding. */
        public final boolean accidental;
        /** Door 4: true when the carrier turned THEMSELVES by the Rite of the First Night (sire = self). */
        public final boolean ritual;
        /** The Vampire Church (§F14): true when the gift was BESTOWED at a temple rite (sire = the officiant). */
        public final boolean bestowed;
        LineageEntry(UUID sire, long when, boolean cured) {
            this(sire, when, cured, false);
        }
        LineageEntry(UUID sire, long when, boolean cured, boolean accidental) {
            this(sire, when, cured, accidental, false);
        }
        LineageEntry(UUID sire, long when, boolean cured, boolean accidental, boolean ritual) {
            this(sire, when, cured, accidental, ritual, false);
        }
        LineageEntry(UUID sire, long when, boolean cured, boolean accidental, boolean ritual, boolean bestowed) {
            this.sire = sire; this.when = when; this.cured = cured; this.accidental = accidental;
            this.ritual = ritual; this.bestowed = bestowed;
        }
    }

    /** A Door 3 accidental onset in progress: the feeder, when the sickness took root, and which curse it grants (1.4.23). */
    public record OnsetState(UUID sire, long startedAt, Subrace subrace) {
        public OnsetState(UUID sire, long startedAt) { this(sire, startedAt, Subrace.VAMPIRE); }
        public Subrace subraceOrVampire() { return subrace == null ? Subrace.VAMPIRE : subrace; }
    }

    /** A race choice staged by /race select, applied by /race confirm. */
    public record StagedSelection(Race race, Subrace subrace) {}

    private final ArgutusRaces plugin;
    private final RaceStore store;

    // Per-player storage lifecycle (1.4.5, audit CRIT-1): a player's
    // record is loaded FRESH from its own players/<uuid>.yml on join or
    // first touch, and written back only by the server that has it
    // loaded, only when it actually changed (dirtyPlayers). Offline
    // players' files are never rewritten — the ArgutusCore 1.4.0
    // lifecycle that makes the shared bind-mounted directory safe.
    // Citizens (no join event) get the same discipline per citizen id.
    private final Set<UUID> loadedPlayers = new HashSet<>();
    private final Set<UUID> dirtyPlayers = new HashSet<>();
    private final Set<UUID> loadedCitizens = new HashSet<>();
    private final Set<UUID> dirtyCitizens = new HashSet<>();

    private final Map<UUID, Race> races = new HashMap<>();
    private final Map<UUID, Boolean> kits = new HashMap<>();
    private final Map<UUID, Subrace> subraces = new HashMap<>();
    private final Map<UUID, Long> vampireSince = new HashMap<>();
    private final Map<UUID, Long> werewolfSince = new HashMap<>();
    private final Map<UUID, Long> wardExpiry = new HashMap<>();
    private final Map<UUID, PendingTurning> pendingTurnings = new HashMap<>();
    private final Map<UUID, OnsetState> onsets = new HashMap<>();            // players, persisted
    private final Map<UUID, List<Long>> exposures = new HashMap<>(); // players, persisted
    private final Map<UUID, OnsetState> citizenOnsets = new HashMap<>();     // citizens, persisted
    private final Map<UUID, List<Long>> citizenExposures = new HashMap<>();
    private final Map<UUID, LineageEntry> lineage = new HashMap<>();
    private final Set<UUID> vampireHistory = new HashSet<>();   // ever carried VAMPIRE (persisted)
    private final Set<UUID> werewolfHistory = new HashSet<>();  // ever carried WEREWOLF (persisted, 1.4.23)
    private final Map<UUID, Integer> relapseStages = new HashMap<>(); // runtime cache of Faith's stage
    private final Set<UUID> pendingBaseChoice = new HashSet<>();

    // Morph state (1.4.17, persisted per player): the manifestation
    // roll (once, ever), the held unlock + granting channel, the
    // first-morph fact (the omen repeats until then), and the personal
    // church-beacon toggle (absent = config default).
    private final Set<UUID> morphRolled = new HashSet<>();
    // PER-FORM unlock record (Tyler's design change): form -> granting
    // channel, per character. THE one unlock state all twelve
    // channels write (through grantForm). morphUnlocked/morphSource
    // as single facts are gone; the store migrates legacy records in.
    private final Map<UUID, Map<MorphForm, String>> morphForms = new HashMap<>();
    private final Set<UUID> morphBatRolled = new HashSet<>();
    private final Set<UUID> morphWolfRolled = new HashSet<>();
    // Full-moon forced state (1.4.23, runtime): werewolves currently held
    // in wolf form by the moon. Derived from world time every engine
    // tick (EffectsEngine), never persisted — dawn recomputes it away.
    private final Set<UUID> wolfForced = new HashSet<>();
    private final Map<UUID, MorphForm> morphLastForms = new HashMap<>();
    private final Map<UUID, Long> morphTeachReadyAt = new HashMap<>();
    private final Map<UUID, Long> morphPetitions = new HashMap<>();
    private final Map<UUID, Long> morphDebts = new HashMap<>();
    private final Map<UUID, Map<String, Long>> morphFeatProgress = new HashMap<>();
    private final Set<UUID> morphUsed = new HashSet<>();
    private final Map<UUID, Boolean> morphBeaconToggles = new HashMap<>();
    // Armor stow (1.4.21, persisted): the four pieces a morph set
    // aside, ArmorStowLogic.Slot order. Written through to the record
    // on the morph's own save, so the armor outlives the session.
    private final Map<UUID, ItemStack[]> morphStowedArmor = new HashMap<>();
    private final MorphChurchStore churchStore;

    // Citizen morph state (1.4.17, founder-agnostic): citizens carry
    // the same one-roll-ever morph discipline in their own records —
    // they are patient zeros for their lines and churches too. The
    // retained lineage sire keeps a citizen's sire line readable after
    // their onset completes (the onset sire itself clears, as before).
    private final Map<UUID, UUID> citizenLineage = new HashMap<>();
    private final Map<UUID, Long> citizenTeachReadyAt = new HashMap<>();
    private final Set<UUID> citizenMorphRolled = new HashSet<>();
    private final Set<UUID> citizenMorphUnlocked = new HashSet<>();
    private final Map<UUID, String> citizenMorphSources = new HashMap<>();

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
        this.store = new RaceStore(plugin.getDataFolder(), plugin.getLogger());
        this.churchStore = new MorphChurchStore(plugin.getDataFolder(), plugin.getLogger());
        RaceStore.MigrationResult migration = store.migrateLegacy();
        if (migration.migrated()) {
            plugin.getLogger().info("Races storage migration (1.4.5, audit CRIT-1): wrote "
                    + migration.players() + " per-player files and " + migration.citizens()
                    + " citizen files out of players.yml"
                    + (migration.backupName().isEmpty() ? " (legacy file could not be retired — see warning)."
                            : "; legacy players.yml retired to " + migration.backupName() + " (kept, never deleted)."));
        }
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
        werewolfSince.clear();
        wardExpiry.clear();
        pendingTurnings.clear();
        onsets.clear();
        exposures.clear();
        citizenOnsets.clear();
        citizenExposures.clear();
        lineage.clear();
        vampireHistory.clear();
        werewolfHistory.clear();
        relapseStages.clear();
        pendingBaseChoice.clear();
        morphRolled.clear();
        morphForms.clear();
        morphBatRolled.clear();
        morphWolfRolled.clear();
        wolfForced.clear();
        morphLastForms.clear();
        morphTeachReadyAt.clear();
        morphPetitions.clear();
        morphDebts.clear();
        morphFeatProgress.clear();
        morphUsed.clear();
        morphBeaconToggles.clear();
        morphStowedArmor.clear();
        citizenLineage.clear();
        citizenTeachReadyAt.clear();
        citizenMorphRolled.clear();
        citizenMorphUnlocked.clear();
        citizenMorphSources.clear();
        loadedPlayers.clear();
        dirtyPlayers.clear();
        loadedCitizens.clear();
        dirtyCitizens.clear();
        // Citizens are not join-driven: every citizen record on disk loads now.
        for (UUID cid : store.citizenIds()) loadCitizenFresh(cid);
        // Players load fresh on join; anyone already online (a plugin
        // reload) loads now, so no read ever serves boot-stale state.
        for (Player p : Bukkit.getOnlinePlayers()) loadPlayerFresh(p.getUniqueId());
    }

    /**
     * (Re)loads one player's record FRESH from players/<uuid>.yml,
     * replacing whatever this server held for them. Called on join and
     * on first touch of an unloaded record — in the shared directory
     * the file on disk may have been written by the other server.
     */
    public void loadPlayerFresh(UUID uuid) {
        evictPlayer(uuid);
        loadedPlayers.add(uuid);
        RaceStore.PlayerRecord rec = store.readPlayer(uuid);
        if (rec != null) applyRecord(uuid, rec);
        migrateLegacyVampire(uuid);
        settleMorphState(uuid);
    }

    private void ensureLoaded(UUID uuid) {
        if (uuid != null && !loadedPlayers.contains(uuid)) loadPlayerFresh(uuid);
    }

    private void loadCitizenFresh(UUID cid) {
        citizenOnsets.remove(cid);
        citizenExposures.remove(cid);
        citizenLineage.remove(cid);
        citizenTeachReadyAt.remove(cid);
        citizenMorphRolled.remove(cid);
        citizenMorphUnlocked.remove(cid);
        citizenMorphSources.remove(cid);
        loadedCitizens.add(cid);
        RaceStore.CitizenRecord rec = store.readCitizen(cid);
        if (rec == null) return;
        if (rec.sire != null && rec.started > 0) {
            try {
                Subrace os = Subrace.fromName(rec.onsetSubrace);
                citizenOnsets.put(cid, new OnsetState(UUID.fromString(rec.sire), rec.started,
                        os == null ? Subrace.VAMPIRE : os));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.exposureTimes != null && !rec.exposureTimes.isEmpty()) {
            citizenExposures.put(cid, new ArrayList<>(rec.exposureTimes));
        }
        if (rec.lineageSire != null) {
            try {
                citizenLineage.put(cid, UUID.fromString(rec.lineageSire));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.morphTeachReadyAt > 0) citizenTeachReadyAt.put(cid, rec.morphTeachReadyAt);
        if (rec.morphRolled) citizenMorphRolled.add(cid);
        if (rec.morphUnlocked) citizenMorphUnlocked.add(cid);
        if (rec.morphSource != null) citizenMorphSources.put(cid, rec.morphSource);
        // 1.4.17: a citizen with a races record has entered the system —
        // their one manifestation roll rides this load (citizen
        // creation/onset time), stored once, exactly as a player's.
        rollCitizenManifestation(cid);
        if (dirtyCitizens.contains(cid)) flushCitizen(cid);
    }

    private void ensureCitizenLoaded(UUID cid) {
        if (cid != null && !loadedCitizens.contains(cid)) loadCitizenFresh(cid);
    }

    private void applyRecord(UUID uuid, RaceStore.PlayerRecord rec) {
        Race race = Race.fromName(rec.race);
        if (race != null) races.put(uuid, race);
        kits.put(uuid, rec.kit);
        Subrace sub = Subrace.fromName(rec.subrace);
        if (sub != null) subraces.put(uuid, sub);
        if (rec.vampireHistory) vampireHistory.add(uuid);
        if (rec.werewolfHistory) werewolfHistory.add(uuid);
        if (sub == Subrace.VAMPIRE) vampireHistory.add(uuid);
        if (rec.vampireSince > 0) {
            vampireSince.put(uuid, rec.vampireSince);
            vampireHistory.add(uuid);
        }
        if (rec.werewolfSince > 0) {
            werewolfSince.put(uuid, rec.werewolfSince);
            werewolfHistory.add(uuid);
        }
        if (rec.wardUntil > 0) wardExpiry.put(uuid, rec.wardUntil);
        if (rec.turningSire != null && rec.turningCompletes > 0) {
            try {
                Subrace ts = Subrace.fromName(rec.turningSubrace);
                pendingTurnings.put(uuid, new PendingTurning(UUID.fromString(rec.turningSire),
                        rec.turningCompletes, ts == null ? Subrace.VAMPIRE : ts));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.baseChoicePending) pendingBaseChoice.add(uuid);
        if (rec.onsetSire != null && rec.onsetStarted > 0) {
            try {
                Subrace os = Subrace.fromName(rec.onsetSubrace);
                onsets.put(uuid, new OnsetState(UUID.fromString(rec.onsetSire), rec.onsetStarted,
                        os == null ? Subrace.VAMPIRE : os));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.exposureTimes != null && !rec.exposureTimes.isEmpty()) {
            exposures.put(uuid, new ArrayList<>(rec.exposureTimes));
        }
        if (rec.hasLineage && rec.lineageSire != null) {
            try {
                lineage.put(uuid, new LineageEntry(UUID.fromString(rec.lineageSire),
                        rec.lineageWhen, rec.lineageCured, rec.lineageAccidental, rec.lineageRitual,
                        rec.lineageBestowed));
                vampireHistory.add(uuid);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.morphRolled) morphRolled.add(uuid);
        if (rec.morphBatRolled) morphBatRolled.add(uuid);
        if (rec.morphWolfRolled) morphWolfRolled.add(uuid);
        Map<MorphForm, String> grants = new EnumMap<>(MorphForm.class);
        for (Map.Entry<String, String> e : rec.morphForms.entrySet()) {
            MorphForm f = MorphForm.fromName(e.getKey());
            if (f != null) grants.put(f, e.getValue());
        }
        if (!grants.isEmpty()) morphForms.put(uuid, grants);
        MorphForm lastForm = MorphForm.fromName(rec.morphLastForm);
        if (lastForm != null) morphLastForms.put(uuid, lastForm);
        if (rec.morphTeachReadyAt > 0) morphTeachReadyAt.put(uuid, rec.morphTeachReadyAt);
        if (rec.morphPetitionAt > 0) morphPetitions.put(uuid, rec.morphPetitionAt);
        if (rec.morphDebtUntil > 0) morphDebts.put(uuid, rec.morphDebtUntil);
        if (!rec.morphFeats.isEmpty()) morphFeatProgress.put(uuid, new HashMap<>(rec.morphFeats));
        if (rec.morphUsed) morphUsed.add(uuid);
        if (rec.morphBeacons != null) morphBeaconToggles.put(uuid, rec.morphBeacons);
        if (rec.hasStowedArmor()) {
            List<ItemStack> stow = ArmorStowLogic.fixed(rec.morphStowedArmor);
            morphStowedArmor.put(uuid, stow.toArray(new ItemStack[0]));
        }
    }

    private RaceStore.PlayerRecord recordFromMaps(UUID uuid) {
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        Race race = races.get(uuid);
        rec.race = race == null ? null : race.name();
        rec.kit = kits.getOrDefault(uuid, false);
        Subrace sub = subraces.get(uuid);
        rec.subrace = sub == null ? null : sub.name();
        rec.vampireHistory = vampireHistory.contains(uuid);
        rec.werewolfHistory = werewolfHistory.contains(uuid);
        rec.vampireSince = vampireSince.getOrDefault(uuid, 0L);
        rec.werewolfSince = werewolfSince.getOrDefault(uuid, 0L);
        rec.wardUntil = wardExpiry.getOrDefault(uuid, 0L);
        PendingTurning turning = pendingTurnings.get(uuid);
        if (turning != null) {
            rec.turningSire = turning.sire().toString();
            rec.turningCompletes = turning.completesAt();
            rec.turningSubrace = turning.subraceOrVampire().name();
        }
        rec.baseChoicePending = pendingBaseChoice.contains(uuid);
        OnsetState onset = onsets.get(uuid);
        if (onset != null) {
            rec.onsetSire = onset.sire().toString();
            rec.onsetStarted = onset.startedAt();
            rec.onsetSubrace = onset.subraceOrVampire().name();
        }
        List<Long> exp = exposures.get(uuid);
        if (exp != null) rec.exposureTimes = new ArrayList<>(exp);
        LineageEntry entry = lineage.get(uuid);
        if (entry != null) {
            rec.hasLineage = true;
            rec.lineageSire = entry.sire.toString();
            rec.lineageWhen = entry.when;
            rec.lineageCured = entry.cured;
            rec.lineageAccidental = entry.accidental;
            rec.lineageRitual = entry.ritual;
            rec.lineageBestowed = entry.bestowed;
        }
        rec.morphRolled = morphRolled.contains(uuid);
        rec.morphBatRolled = morphBatRolled.contains(uuid);
        rec.morphWolfRolled = morphWolfRolled.contains(uuid);
        Map<MorphForm, String> grantsNow = morphForms.get(uuid);
        if (grantsNow != null) {
            for (Map.Entry<MorphForm, String> e : grantsNow.entrySet()) {
                rec.morphForms.put(e.getKey().name(), e.getValue());
            }
            // The legacy pair mirrors the default form's grant so any
            // older reader of the file still sees a truthful unlock.
            MorphForm primary = MorphForm.forIdentity(races.get(uuid), subraces.get(uuid));
            if (primary != null && grantsNow.containsKey(primary)) {
                rec.morphUnlocked = true;
                rec.morphSource = grantsNow.get(primary);
            }
        }
        MorphForm lastNow = morphLastForms.get(uuid);
        rec.morphLastForm = lastNow == null ? null : lastNow.name();
        Long tr = morphTeachReadyAt.get(uuid);
        rec.morphTeachReadyAt = tr == null ? 0L : tr;
        Long pet = morphPetitions.get(uuid);
        rec.morphPetitionAt = pet == null ? 0L : pet;
        Long debt = morphDebts.get(uuid);
        rec.morphDebtUntil = debt == null ? 0L : debt;
        Map<String, Long> featsNow = morphFeatProgress.get(uuid);
        if (featsNow != null) rec.morphFeats.putAll(featsNow);
        rec.morphUsed = morphUsed.contains(uuid);
        rec.morphBeacons = morphBeaconToggles.get(uuid);
        ItemStack[] stowNow = morphStowedArmor.get(uuid);
        if (stowNow != null) rec.morphStowedArmor = new ArrayList<>(java.util.Arrays.asList(stowNow));
        return rec;
    }

    private RaceStore.CitizenRecord citizenRecordFromMaps(UUID cid) {
        RaceStore.CitizenRecord rec = new RaceStore.CitizenRecord();
        OnsetState onset = citizenOnsets.get(cid);
        if (onset != null) {
            rec.sire = onset.sire().toString();
            rec.started = onset.startedAt();
            rec.onsetSubrace = onset.subraceOrVampire().name();
        }
        List<Long> exp = citizenExposures.get(cid);
        if (exp != null) rec.exposureTimes = new ArrayList<>(exp);
        UUID lineageSire = citizenLineage.get(cid);
        if (lineageSire != null) rec.lineageSire = lineageSire.toString();
        rec.morphRolled = citizenMorphRolled.contains(cid);
        rec.morphUnlocked = citizenMorphUnlocked.contains(cid);
        rec.morphSource = citizenMorphSources.get(cid);
        Long ctr = citizenTeachReadyAt.get(cid);
        rec.morphTeachReadyAt = ctr == null ? 0L : ctr;
        return rec;
    }

    private void evictPlayer(UUID uuid) {
        races.remove(uuid);
        kits.remove(uuid);
        subraces.remove(uuid);
        vampireSince.remove(uuid);
        werewolfSince.remove(uuid);
        wardExpiry.remove(uuid);
        pendingTurnings.remove(uuid);
        onsets.remove(uuid);
        exposures.remove(uuid);
        lineage.remove(uuid);
        vampireHistory.remove(uuid);
        werewolfHistory.remove(uuid);
        pendingBaseChoice.remove(uuid);
        morphRolled.remove(uuid);
        morphForms.remove(uuid);
        morphBatRolled.remove(uuid);
        morphWolfRolled.remove(uuid);
        wolfForced.remove(uuid);
        morphLastForms.remove(uuid);
        morphTeachReadyAt.remove(uuid);
        morphPetitions.remove(uuid);
        morphDebts.remove(uuid);
        morphFeatProgress.remove(uuid);
        morphUsed.remove(uuid);
        morphBeaconToggles.remove(uuid);
        morphStowedArmor.remove(uuid);
        relapseStages.remove(uuid);
        loadedPlayers.remove(uuid);
        dirtyPlayers.remove(uuid);
    }

    private void touch(UUID uuid) {
        if (uuid != null) dirtyPlayers.add(uuid);
    }

    private void touchCitizen(UUID cid) {
        if (cid != null) dirtyCitizens.add(cid);
    }

    /**
     * The subrace migration (SPEC, settled 2026-11-27): the old standalone
     * VAMPIRE race becomes base race + Vampire subrace. Tyler's record is
     * settled law (TREANT + Vampire = the Cursed Treant); every other holder
     * keeps the subrace and owes a one-time base-race choice at first login.
     * Runs per record at load — migrated records no longer read race=VAMPIRE.
     */
    private void migrateLegacyVampire(UUID uuid) {
        if (races.get(uuid) != Race.VAMPIRE) return;
        switch (SubraceLogic.migrationFor(uuid.toString(), "VAMPIRE")) {
            case TYLER_CURSED_TREANT -> {
                races.put(uuid, Race.TREANT);
                subraces.put(uuid, Subrace.VAMPIRE);
                vampireSince.putIfAbsent(uuid, System.currentTimeMillis());
                vampireHistory.add(uuid);
                plugin.getLogger().info("Subrace migration: " + uuid
                        + " VAMPIRE -> TREANT + Vampire subrace (the Cursed Treant, settled).");
                touch(uuid);
                flushPlayer(uuid);
            }
            case PROMPT_BASE_CHOICE -> {
                races.remove(uuid);
                subraces.put(uuid, Subrace.VAMPIRE);
                vampireSince.putIfAbsent(uuid, System.currentTimeMillis());
                vampireHistory.add(uuid);
                pendingBaseChoice.add(uuid);
                plugin.getLogger().info("Subrace migration: " + uuid
                        + " keeps the Vampire subrace and owes a base-race choice at login.");
                touch(uuid);
                flushPlayer(uuid);
            }
            case NONE -> {
            }
        }
    }

    /** Persists every record this server changed since its last write — each to its OWN file. */
    public void save() {
        for (UUID uuid : new ArrayList<>(dirtyPlayers)) flushPlayer(uuid);
        for (UUID cid : new ArrayList<>(dirtyCitizens)) flushCitizen(cid);
    }

    /** Full flush for plugin disable: every loaded record, dirty or not, settles to its own file. */
    public void saveAll() {
        for (UUID uuid : new ArrayList<>(loadedPlayers)) flushPlayer(uuid);
        for (UUID cid : new ArrayList<>(loadedCitizens)) flushCitizen(cid);
    }

    private void flushPlayer(UUID uuid) {
        if (!loadedPlayers.contains(uuid)) return;
        RaceStore.PlayerRecord rec = recordFromMaps(uuid);
        // A stateless record with no file yet writes nothing (no junk files
        // for players who joined and left without ever interacting).
        if (!rec.isEmpty() || store.playerFile(uuid).exists()) {
            store.writePlayer(uuid, rec);
        }
        dirtyPlayers.remove(uuid);
    }

    private void flushCitizen(UUID cid) {
        if (!loadedCitizens.contains(cid)) return;
        RaceStore.CitizenRecord rec = citizenRecordFromMaps(cid);
        if (!rec.isEmpty() || store.citizenFile(cid).exists()) {
            store.writeCitizen(cid, rec);
        }
        dirtyCitizens.remove(cid);
    }

    // ------------------------------------------------------------ base races

    public Race getRace(UUID uuid) {
        ensureLoaded(uuid);
        return races.get(uuid);
    }

    public Race getRace(Player player) {
        return getRace(player.getUniqueId());
    }

    public boolean hasRace(Player player) {
        return hasRace(player.getUniqueId());
    }

    /**
     * The UUID twin of {@link #hasRace(Player)} — THE seam ArgutusFaith
     * resolves reflectively for its §F14 bestowal pre-check (exact
     * signature: public boolean hasRace(UUID)). One read behind both
     * overloads, so they cannot disagree: a base race record present.
     * The bestow seam itself refuses a raceless recipient regardless —
     * this read only lets Faith skip the offer earlier. Null-safe: no
     * uuid, no race.
     */
    public boolean hasRace(UUID uuid) {
        if (uuid == null) return false;
        return getRace(uuid) != null;
    }

    /**
     * THE PERMANENCE RULE — one home, every leg (Interface Law, parity
     * audit V1): a race choice is open only while the player has no race
     * yet, or still owes the base choice from the subrace migration. Once
     * a race is settled, {@link #setRace} refuses and NO surface — GUI
     * confirm click, text confirm, or any future caller — can overwrite
     * it. The only overwrite of a settled race is the admin door
     * ({@link #forceSetRace}, /race set); turning and cure never pass
     * through here (they move the subrace, not the base race). Pure and
     * static so the rule itself is unit-testable and every leg inherits
     * it from the manager instead of re-checking (or forgetting to).
     */
    public static boolean raceChoiceOpen(boolean hasRace, boolean pendingBaseChoice) {
        return !hasRace || pendingBaseChoice;
    }

    /** The permanence rule read for one player. */
    public boolean raceChoiceOpen(UUID uuid) {
        ensureLoaded(uuid);
        return raceChoiceOpen(races.get(uuid) != null, pendingBaseChoice.contains(uuid));
    }

    /**
     * THE SIRE GATE — one home, every leg (Interface Law; parity audit
     * V7 put the offer behind it, re-audit N1 puts the target picker
     * behind it too): a turning offer may be made — and the picker
     * that browses targets for one may be opened — only by a vampire
     * whose sire cooldown has run out. Pure and static so the rule
     * itself is unit-testable; RaceCommand.sireMayTurn reads it and
     * adds the refusal wording, and every surface (text command, offer
     * clicks, picker open) inherits the decision from here instead of
     * re-deciding (or forgetting to).
     */
    public static boolean sireGateOpen(boolean vampire, boolean onCooldown) {
        return vampire && !onCooldown;
    }

    /** The sire gate read for one player. */
    public boolean sireGateOpen(UUID uuid) {
        return sireGateOpen(isVampire(uuid), sireOnCooldown(uuid));
    }

    /**
     * The two-curse sire gate (1.4.23): a carrier of EITHER curse whose
     * sire cooldown has run out may offer a turning — of their OWN curse
     * (the offer carries the sire's subrace; see RaceCommand).
     */
    public boolean carrierSireGateOpen(UUID uuid) {
        return sireGateOpen(isVampire(uuid) || isWerewolf(uuid), sireOnCooldown(uuid));
    }

    /** The curse this sire turns others to: their own carried subrace, or null. */
    public Subrace turningSubraceOf(UUID uuid) {
        return getSubrace(uuid);
    }

    public boolean setRace(Player player, Race race, boolean giveKitIfFirst) {
        return setRace(player, race, null, giveKitIfFirst);
    }

    /**
     * Applies a player's own race choice (pick menu, /race select +
     * confirm). Returns false — changing nothing — when the permanence
     * rule refuses: a settled race with no base choice owed.
     */
    public boolean setRace(Player player, Race race, Subrace subrace, boolean giveKitIfFirst) {
        UUID uuid = player.getUniqueId();
        ensureLoaded(uuid);
        if (!raceChoiceOpen(uuid)) return false;
        return applyRace(player, race, subrace, giveKitIfFirst);
    }

    /** The admin door (/race set): the one sanctioned overwrite of a settled race. */
    public boolean forceSetRace(Player player, Race race, Subrace subrace, boolean giveKitIfFirst) {
        ensureLoaded(player.getUniqueId());
        return applyRace(player, race, subrace, giveKitIfFirst);
    }

    private boolean applyRace(Player player, Race race, Subrace subrace, boolean giveKitIfFirst) {
        UUID uuid = player.getUniqueId();
        touch(uuid);
        races.put(uuid, race);
        pendingBaseChoice.remove(uuid);
        staged.remove(uuid);
        rollBaseManifestation(uuid); // 1.4.17: the base-form roll rides race-set (persisted by the save below)
        if (subrace != null) {
            boolean newlyCarried = subraces.get(uuid) != subrace;
            subraces.put(uuid, subrace);
            if (subrace == Subrace.VAMPIRE) vampireHistory.add(uuid);
            if (subrace == Subrace.WEREWOLF) {
            werewolfHistory.add(uuid);
            werewolfSince.put(uuid, System.currentTimeMillis());
        }
            if (newlyCarried) {
                if (subrace == Subrace.WEREWOLF) werewolfSince.put(uuid, System.currentTimeMillis());
                else vampireSince.put(uuid, System.currentTimeMillis());
            }
            Bukkit.getPluginManager().callEvent(new SubraceGrantedEvent(
                    uuid, subrace, SubraceLogic.GrantSource.SELECTION, null));
        }
        clearManagedEffects(player);
        applyAttributes(player);
        updateTabPrefix(player);
        if (giveKitIfFirst && !kits.getOrDefault(uuid, false)) {
            giveKit(player, race);
            kits.put(uuid, true);
        }
        save();
        return true;
    }

    /**
     * A player object going away (quit): settle + save + evict (the Core
     * lifecycle). This server owns the record while the player is online
     * here; once saved at quit, their file is never touched again by this
     * server until their next join — on either server.
     */
    public void handleQuit(Player player) {
        UUID uuid = player.getUniqueId();
        if (loadedPlayers.contains(uuid)) {
            flushPlayer(uuid);
            evictPlayer(uuid);
        }
        managedEffects.remove(uuid);
        drainDebt.remove(uuid);
        offers.remove(uuid);
        staged.remove(uuid);
        relapseStages.remove(uuid);
    }

    // --------------------------------------------------------------- subrace

    public Subrace getSubrace(UUID uuid) {
        ensureLoaded(uuid);
        return subraces.get(uuid);
    }

    public boolean isVampire(UUID uuid) {
        ensureLoaded(uuid);
        return subraces.get(uuid) == Subrace.VAMPIRE || races.get(uuid) == Race.VAMPIRE;
    }

    public boolean isVampire(Player player) {
        return isVampire(player.getUniqueId());
    }

    /** Carries the WEREWOLF subrace (1.4.23) — the second content of the one slot. */
    public boolean isWerewolf(UUID uuid) {
        ensureLoaded(uuid);
        return subraces.get(uuid) == Subrace.WEREWOLF;
    }

    public boolean isWerewolf(Player player) {
        return isWerewolf(player.getUniqueId());
    }

    /** Carries ANY subrace (either curse) — the mutual-exclusion read. */
    public boolean carriesSubrace(UUID uuid) {
        return getSubrace(uuid) != null;
    }

    private boolean isWerewolfStored(UUID uuid) {
        if (uuid == null) return false;
        if (loadedPlayers.contains(uuid)) return subraces.get(uuid) == Subrace.WEREWOLF;
        RaceStore.PlayerRecord rec = store.readPlayer(uuid);
        if (rec != null) return Subrace.WEREWOLF == Subrace.fromName(rec.subrace);
        com.argutus.races.hook.NpcsHook.CitizenInfo info = plugin.getNpcsHook().citizen(uuid);
        return info != null && info.alreadyWerewolf();
    }

    // ------------------------------------------- full-moon forced state

    /** The engine's per-tick forced-state write (derived from moon + night each tick; dawn clears it). */
    public void setWolfForced(UUID uuid, boolean forced) {
        if (uuid == null) return;
        if (forced) wolfForced.add(uuid); else wolfForced.remove(uuid);
    }

    /** True while the full moon holds this werewolf in wolf form (unmorph refused, hostile read on). */
    public boolean isWolfForced(UUID uuid) {
        return uuid != null && wolfForced.contains(uuid);
    }

    /**
     * THE HOMELAND FACTOR (1.4.23, cross-plugin seam with Factions
     * 1.6.15): the multiplier on this werewolf's night hunger-drain
     * PENALTY at their current position — WerewolfLogic's pure decision
     * over the FactionsHook homeland read (own faction's composition +
     * own-land standing) and the player's EFFECTIVE race (Subrace
     * Unity: a werewolf carrier is werewolf-effective). 1.0 whenever
     * anything is unreadable: no relief on an unverifiable claim.
     */
    public double werewolfHomelandPenaltyFactor(Player player) {
        if (player == null || !isWerewolf(player.getUniqueId())) return 1.0;
        com.argutus.races.hook.FactionsHook.HomelandInfo info =
                plugin.getFactionsHook().homelandOf(player.getUniqueId(), player.getLocation());
        if (info == null) return 1.0;
        String effective = effectiveRaceId(player.getUniqueId());
        return WerewolfLogic.homelandPenaltyFactor("werewolf".equals(effective), info.inOwnLand(),
                info.compositionStatus(), info.compositionRace(), effective);
    }

    /**
     * SUBRACE UNITY: the one effective-race function every ethnostate-facing
     * consumer reads (Factions composition/homeland via its hook, NPC
     * migration, recruitment). VAMPIRE when the subrace is carried, else the
     * base race; null when the player has no base race yet.
     */
    public Race getEffectiveRace(UUID uuid) {
        ensureLoaded(uuid);
        String id = SubraceLogic.effectiveRaceId(
                races.get(uuid) == null ? null : races.get(uuid).name(),
                subraces.get(uuid) == null ? null : subraces.get(uuid).name());
        // WEREWOLF resolves through its legacy Race row exactly as
        // VAMPIRE does (1.4.23): the enum name IS the effective race
        // ArgutusFactions' composition/homeland hook reads.
        return id == null ? null : Race.fromName(id);
    }

    /**
     * The string effective-race id (the seam string consumers read):
     * "vampire" / "werewolf" while a subrace is carried, else the base
     * race id — computed from SubraceLogic directly (1.4.23).
     */
    public String effectiveRaceId(UUID uuid) {
        ensureLoaded(uuid);
        String id = SubraceLogic.effectiveRaceId(
                races.get(uuid) == null ? null : races.get(uuid).name(),
                subraces.get(uuid) == null ? null : subraces.get(uuid).name());
        return id == null ? null : id.toLowerCase(Locale.ROOT);
    }

    /** Bespoke variant id ("CURSED_TREANT"/"BLOOD_DEMON") or null. */
    public String variantOf(UUID uuid) {
        ensureLoaded(uuid);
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
        ensureLoaded(uuid);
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
        if (isWerewolf(uuid)) return Subrace.WEREWOLF.getColor();
        Race base = races.get(uuid);
        return base == null ? NamedTextColor.WHITE : base.getColor();
    }

    /** The signature active currently holding the slot (subrace wins). */
    public String spellNameOf(UUID uuid) {
        ensureLoaded(uuid);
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

    /** The werewolf sibling (1.4.23, Faith cure seam): when the carried WEREWOLF subrace took hold, or 0. */
    public long werewolfSinceMillis(UUID uuid) {
        return isWerewolf(uuid) ? werewolfSince.getOrDefault(uuid, 0L) : 0L;
    }

    /**
     * THE generic since seam (1.4.23): the turning instant of whichever
     * subrace is carried — Faith's generalized cure reads
     * subraceSinceMillis with vampireSinceMillis/werewolfSinceMillis
     * as its per-subrace fallbacks. 0 when no subrace is carried.
     */
    public long subraceSinceMillis(UUID uuid) {
        if (isVampire(uuid)) return vampireSinceMillis(uuid);
        if (isWerewolf(uuid)) return werewolfSinceMillis(uuid);
        return 0L;
    }

    public boolean hasPendingBaseChoice(UUID uuid) {
        ensureLoaded(uuid);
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
        ensureLoaded(uuid);
        // MUTUAL EXCLUSION (1.4.23): the one slot — any standing subrace
        // (same or other curse) refuses the grant; curing is the only way
        // through. SubraceLogic.grantCheck is the pure decision.
        if (subrace == null || subraces.containsKey(uuid)) return false;
        touch(uuid);
        subraces.put(uuid, subrace);
        if (subrace == Subrace.VAMPIRE) {
            vampireHistory.add(uuid);
            vampireSince.put(uuid, System.currentTimeMillis());
        }
        if (subrace == Subrace.WEREWOLF) werewolfHistory.add(uuid);
        // Sire lineage is recorded in the SAME store shape for either
        // curse (1.4.23): who turned whom, when, and by which door.
        if (sire != null) {
            lineage.put(uuid, new LineageEntry(sire, System.currentTimeMillis(), false, accidental,
                    SubraceLogic.ritualLineage(source), SubraceLogic.bestowedLineage(source)));
            if (subrace == Subrace.VAMPIRE) vampireHistory.add(uuid);
        }
        pendingTurnings.remove(uuid);
        onsets.remove(uuid);
        if (subrace == Subrace.VAMPIRE) {
            rollBatManifestation(uuid); // 1.4.17: a turning rolls for the BAT — independent of the base roll
        } else if (subrace == Subrace.WEREWOLF) {
            rollWolfManifestation(uuid); // 1.4.23: a turning rolls for the WOLF — its own one-roll-ever
        }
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
     * THE BESTOWAL SEAM — the one new Races method of the Vampire Church
     * package (FAITH-SPEC §F14, Races 1.4.15; exact signature: public boolean
     * bestowVampire(UUID recipient, UUID sire)). ArgutusFaith calls this
     * reflectively when a vampire-founded church bestows the gift at its
     * temple: the officiant stands as sire. The grant lands through the ONE
     * grant door as grantSubrace(recipient, VAMPIRE, BESTOWAL, sire) with
     * the bestowed lineage marker set — progeny counts include the bestowed,
     * as for every other sire. Refuses (false, nothing paid, nothing
     * granted) when ANY of the seam's refusal table holds — the decision
     * itself is the pure SubraceLogic.bestowalDecision: recipient already
     * carries the vampire subrace; recipient has NO base race; a turning is
     * already in progress for the recipient; recipient is BLESSED (Races'
     * own FaithHook read, fail-closed per the 1.4.6 discipline — hook
     * uncertainty reads as blocked); sire cannot pay the hunger cost
     * (subrace.turning.sire-hunger-cost, from the sire's food level — a
     * sire who is not online cannot pay). Otherwise the sire pays the
     * hunger cost, takes the sire cooldown stamp
     * (subrace.turning.cooldown-seconds), and the grant lands.
     */
    public boolean bestowVampire(UUID recipient, UUID sire) {
        return bestowSubrace(recipient, sire, Subrace.VAMPIRE);
    }

    /**
     * THE WEREWOLF BESTOWAL SEAM (1.4.23): the werewolf sibling of
     * {@link #bestowVampire} — same refusal table, same costs (read from
     * the werewolf namespace), the officiant standing as sire. ArgutusFaith
     * may call this reflectively exactly as it calls bestowVampire.
     */
    public boolean bestowWerewolf(UUID recipient, UUID sire) {
        return bestowSubrace(recipient, sire, Subrace.WEREWOLF);
    }

    /**
     * The subrace-parameterized bestowal (1.4.23): ONE seam behind both
     * bestowVampire and bestowWerewolf, so the two curses can never drift
     * apart. Refuses when the recipient already carries the TARGET curse,
     * carries the OTHER curse (mutual exclusion), has no base race, has
     * a turning in progress, is blessed, or the sire cannot pay — the
     * pure SubraceLogic.bestowDecision. Vampire behaviour is identical
     * to the pre-1.4.23 seam (same config keys, same grant door).
     */
    public boolean bestowSubrace(UUID recipient, UUID sire, Subrace target) {
        if (recipient == null || sire == null || target == null) return false;
        ensureLoaded(recipient);
        Player sirePlayer = Bukkit.getPlayer(sire);
        boolean werewolf = target == Subrace.WEREWOLF;
        int cost = werewolf
                ? plugin.getConfig().getInt("werewolf.turning.sire-hunger-cost", 4)
                : plugin.getConfig().getInt("subrace.turning.sire-hunger-cost", 4);
        boolean sireCanPay = sirePlayer != null
                && SubraceLogic.sireCanPay(sirePlayer.getFoodLevel(), cost);
        boolean blessed = plugin.getFaithHook().blessingBlocksTurning(recipient);
        Subrace carried = getSubrace(recipient);
        if (SubraceLogic.bestowDecision(carried == target, carried != null && carried != target,
                getRace(recipient) != null, pendingTurnings.containsKey(recipient), blessed, sireCanPay)
                != SubraceLogic.BestowalDecision.GRANT) {
            return false;
        }
        sirePlayer.setFoodLevel(SubraceLogic.foodAfterTurningCost(sirePlayer.getFoodLevel(), cost));
        stampSireCooldown(sire);
        return grantSubrace(recipient, target, SubraceLogic.GrantSource.BESTOWAL, sire);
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
    /**
     * Removes the WEREWOLF subrace (1.4.23): the mirror of
     * {@link #cureVampire} — the pack is dismissed, the forced state
     * clears, the base race's signature active returns with the slot,
     * and the sire line keeps the record (cured is a status, not an
     * erasure). Also clears a werewolf onset in progress. Returns false
     * when the player carries neither the subrace nor a werewolf onset.
     */
    public boolean cureWerewolf(UUID uuid) {
        ensureLoaded(uuid);
        OnsetState onset = onsets.get(uuid);
        boolean hadWerewolfOnset = onset != null && onset.subraceOrVampire() == Subrace.WEREWOLF;
        if (hadWerewolfOnset) { onsets.remove(uuid); exposures.remove(uuid); touch(uuid); }
        if (subraces.get(uuid) != Subrace.WEREWOLF) {
            if (hadWerewolfOnset) { save(); return true; }
            return false;
        }
        touch(uuid);
        subraces.remove(uuid);
        werewolfSince.remove(uuid);
        wolfForced.remove(uuid);
        LineageEntry entry = lineage.get(uuid);
        if (entry != null) entry.cured = true;
        plugin.getSpellManager().releasePack(uuid);
        save();
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) {
            clearManagedEffects(online);
            applyAttributes(online);
            updateTabPrefix(online);
        }
        return true;
    }

    /** Cures whichever curse the player carries (the /race cure route, 1.4.23): vampire first, then werewolf. */
    public boolean cureSubrace(UUID uuid) {
        if (uuid == null) return false;
        return cureVampire(uuid) || cureWerewolf(uuid);
    }

    public boolean cureVampire(UUID uuid) {
        ensureLoaded(uuid);
        OnsetState onsetNow = onsets.get(uuid);
        boolean hadOnset = onsetNow != null && onsetNow.subraceOrVampire() == Subrace.VAMPIRE
                && onsets.remove(uuid) != null;
        if (hadOnset) { exposures.remove(uuid); touch(uuid); }
        if (subraces.get(uuid) != Subrace.VAMPIRE) {
            if (hadOnset) { save(); return true; }
            return false;
        }
        touch(uuid);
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
        if (uuid == null) return false;
        ensureLoaded(uuid);
        return vampireHistory.contains(uuid)
                || (lineage.containsKey(uuid) && !werewolfHistory.contains(uuid));
    }

    /** Ever carried the WEREWOLF subrace (1.4.23). */
    public boolean hasWerewolfHistory(UUID uuid) {
        if (uuid == null) return false;
        ensureLoaded(uuid);
        return werewolfHistory.contains(uuid);
    }

    /**
     * The lineage's datable turning instant (epoch millis) — THE seam
     * ArgutusFaith resolves reflectively for its §F14.2 founder-stamp
     * backfill, rung 4 (exact signature: public long
     * lineageTurningMillis(UUID)). The answer is the one turning
     * instant the sire-line record carries: LineageEntry.when, written
     * by the grant door at the turning and kept through a cure (cured
     * is a status, not an erasure). 0 when the record carries no
     * datable instant — no lineage entry, or a legacy entry with no
     * recorded time — which Faith's ladder reads as "none datable" and
     * falls to its rung-5 fallback (stamp FALSE + UNRESOLVED). This
     * read never invents a date: an unknown turning stays unknown.
     */
    public long lineageTurningMillis(UUID uuid) {
        if (uuid == null) return 0L;
        ensureLoaded(uuid);
        return lineageTurningMillis(lineage.get(uuid));
    }

    /**
     * The pure read behind {@link #lineageTurningMillis(UUID)}: the
     * entry's recorded instant, or 0 when it carries none. Pure and
     * static so the sentinel rule itself is unit-testable (the
     * raceChoiceOpen pattern).
     */
    public static long lineageTurningMillis(LineageEntry entry) {
        return entry != null ? entry.when : 0L;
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
        if (entry != null && entry.cured) { entry.cured = false; touch(uuid); save(); }
        relapseStages.remove(uuid);
        return true;
    }

    /**
     * FULL RELAPSE restore for the WEREWOLF (1.4.23, Faith cure seam):
     * the exact mirror of {@link #restoreVampire} — restores WEREWOLF
     * through the one grant door, source RELAPSE, when the player has
     * werewolf history; idempotent for a current carrier; refuses
     * cleanly for the never-turned. ArgutusFaith calls this (or
     * {@link #restoreSubrace}) reflectively at its stage-4 equivalent.
     */
    public boolean restoreWerewolf(UUID uuid) {
        if (uuid == null) return false;
        switch (SubraceLogic.restoreDecision(isWerewolf(uuid), hasWerewolfHistory(uuid))) {
            case ALREADY_VAMPIRE -> { return true; }
            case NO_HISTORY -> { return false; }
            case RESTORE -> { }
        }
        if (!grantSubrace(uuid, Subrace.WEREWOLF, SubraceLogic.GrantSource.RELAPSE, null)) return false;
        LineageEntry entry = lineage.get(uuid);
        if (entry != null && entry.cured) { entry.cured = false; touch(uuid); save(); }
        return true;
    }

    /**
     * THE generic restore seam (1.4.23): restores the NAMED subrace
     * ("VAMPIRE"/"WEREWOLF", case-insensitive) through its mirror
     * restore — Faith's generalized cure tries restoreSubrace first,
     * then the per-subrace restoreVampire/restoreWerewolf fallbacks.
     * Unknown names refuse cleanly.
     */
    public boolean restoreSubrace(UUID uuid, String subraceName) {
        Subrace sub = Subrace.fromName(subraceName);
        if (sub == null || uuid == null) return false;
        return sub == Subrace.WEREWOLF ? restoreWerewolf(uuid) : restoreVampire(uuid);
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
        ensureLoaded(uuid);
        LineageEntry e = lineage.get(uuid);
        return e == null ? null : e.sire;
    }

    public LineageEntry lineageOf(UUID uuid) {
        ensureLoaded(uuid);
        return lineage.get(uuid);
    }

    public int progenyCount(UUID sire) {
        // Lineage lives in each progeny's own file now: count from disk,
        // overlaid with this server's in-memory lineage (fresher for the
        // players loaded here, whose latest grants may not be flushed yet).
        Map<UUID, String> sireByProgeny = new HashMap<>();
        for (UUID id : store.playerIds()) {
            RaceStore.PlayerRecord rec = store.readPlayer(id);
            if (rec != null && rec.hasLineage && rec.lineageSire != null) {
                sireByProgeny.put(id, rec.lineageSire);
            }
        }
        for (Map.Entry<UUID, LineageEntry> entry : lineage.entrySet()) {
            sireByProgeny.put(entry.getKey(), entry.getValue().sire.toString());
        }
        int n = 0;
        for (Map.Entry<UUID, String> entry : sireByProgeny.entrySet()) {
            // A self-sire link (Door 4 ritual) is not progeny: nobody sires themselves.
            if (entry.getValue().equals(sire.toString()) && !entry.getKey().equals(sire)) n++;
        }
        return n;
    }

    // --------------------------------------------------------------- turning

    private long offerSequence = 0;

    /**
     * Installs a fresh offer for the target, superseding any standing
     * one, and returns it — the caller hands the returned instance to
     * the prompt, so the prompt (and its close-decline) is bound to
     * THIS offer, not merely to its sire (1.4.11, NEW-1).
     */
    public TurningOffer createOffer(UUID target, UUID sire, long expiresAt) {
        return createOffer(target, sire, expiresAt, Subrace.VAMPIRE);
    }

    /** The two-curse offer (1.4.23): the offer carries the SIRE's curse — accepting turns the target to that subrace. */
    public TurningOffer createOffer(UUID target, UUID sire, long expiresAt, Subrace subrace) {
        TurningOffer offer = new TurningOffer(sire, expiresAt, ++offerSequence,
                subrace == null ? Subrace.VAMPIRE : subrace);
        offers.put(target, offer);
        return offer;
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
        beginTurning(target, sire, completesAt, Subrace.VAMPIRE);
    }

    /** The two-curse turning (1.4.23): the pending turning carries the sire's curse to completion. */
    public void beginTurning(UUID target, UUID sire, long completesAt, Subrace subrace) {
        ensureLoaded(target);
        pendingTurnings.put(target, new PendingTurning(sire, completesAt,
                subrace == null ? Subrace.VAMPIRE : subrace));
        touch(target);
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
                touch(e.getKey());
                if (grantSubrace(e.getKey(), e.getValue().subraceOrVampire(),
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

    /** Onset tuning for one curse (1.4.23): werewolf onsets read the werewolf namespace, vampire onsets the subrace namespace. */
    public int onsetStagesCfg(Subrace subrace) {
        return subrace == Subrace.WEREWOLF
                ? Math.max(1, plugin.getConfig().getInt("werewolf.onset-stages", 3))
                : onsetStagesCfg();
    }

    public long onsetStageMillisCfg(Subrace subrace) {
        return subrace == Subrace.WEREWOLF
                ? Math.max(1L, plugin.getConfig().getLong("werewolf.onset-stage-days", 1L)) * 86_400_000L
                : onsetStageMillisCfg();
    }

    /** Prior feedings this victim suffered inside the rolling window (BEFORE the next one). */
    public int exposureCount(UUID victim) {
        ensureLoaded(victim);
        return SubraceLogic.countFeedingsInWindow(exposures.get(victim),
                System.currentTimeMillis(), accidentalWindowMillis());
    }

    /** Prior exposure stamps inside an arbitrary window (1.4.23: the werewolf accident reads its own window over the shared stamps). */
    public int exposureCountInWindow(UUID victim, long windowMillis) {
        ensureLoaded(victim);
        return SubraceLogic.countFeedingsInWindow(exposures.get(victim),
                System.currentTimeMillis(), windowMillis);
    }

    public int citizenExposureCount(UUID citizenId) {
        ensureCitizenLoaded(citizenId);
        return SubraceLogic.countFeedingsInWindow(citizenExposures.get(citizenId),
                System.currentTimeMillis(), accidentalWindowMillis());
    }

    /** Appends one feeding stamp to a victim's list, pruning stamps outside the accidental window. */
    private void appendExposure(List<Long> list, long whenMillis) {
        list.add(whenMillis);
        long cutoff = whenMillis - accidentalWindowMillis();
        list.removeIf(ts -> ts <= cutoff);
    }

    /** Records one suffered feeding (player victim), pruning out-of-window stamps. */
    public void recordExposure(UUID victim, long whenMillis) {
        ensureLoaded(victim);
        appendExposure(exposures.computeIfAbsent(victim, k -> new ArrayList<>()), whenMillis);
        touch(victim);
        save();
    }

    public void recordCitizenExposure(UUID citizenId, long whenMillis) {
        ensureCitizenLoaded(citizenId);
        appendExposure(citizenExposures.computeIfAbsent(citizenId, k -> new ArrayList<>()), whenMillis);
        touchCitizen(citizenId);
        save();
    }

    /** Begins a staged accidental onset (no-op if already vampire / already in onset). */
    public boolean beginOnset(UUID victim, UUID sire) {
        return beginOnset(victim, sire, Subrace.VAMPIRE);
    }

    /** The two-curse onset (1.4.23): no-op if the victim already carries ANY curse or an onset already runs. */
    public boolean beginOnset(UUID victim, UUID sire, Subrace subrace) {
        if (carriesSubrace(victim) || onsets.containsKey(victim)) return false;
        onsets.put(victim, new OnsetState(sire, System.currentTimeMillis(),
                subrace == null ? Subrace.VAMPIRE : subrace));
        touch(victim);
        save();
        return true;
    }

    public boolean beginCitizenOnset(UUID citizenId, UUID sire) {
        return beginCitizenOnset(citizenId, sire, Subrace.VAMPIRE);
    }

    public boolean beginCitizenOnset(UUID citizenId, UUID sire, Subrace subrace) {
        ensureCitizenLoaded(citizenId);
        if (citizenOnsets.containsKey(citizenId)) return false;
        citizenOnsets.put(citizenId, new OnsetState(sire, System.currentTimeMillis(),
                subrace == null ? Subrace.VAMPIRE : subrace));
        // 1.4.17: the sire is RETAINED as the citizen's lineage sire from
        // the start, so their sire line survives the onset's completion.
        if (sire != null) citizenLineage.put(citizenId, sire);
        touchCitizen(citizenId);
        save();
        return true;
    }

    public OnsetState onsetOf(UUID uuid) { ensureLoaded(uuid); return onsets.get(uuid); }
    public OnsetState citizenOnsetOf(UUID citizenId) { ensureCitizenLoaded(citizenId); return citizenOnsets.get(citizenId); }

    /** Stages completed so far (0..stages) for display; -1 when no onset runs. */
    public int onsetStageOf(UUID uuid) {
        OnsetState o = onsets.get(uuid);
        if (o == null) return -1;
        return SubraceLogic.onsetStage(o.startedAt(), System.currentTimeMillis(),
                onsetStagesCfg(o.subraceOrVampire()), onsetStageMillisCfg(o.subraceOrVampire()));
    }

    /** Death during onset cancels it: turning requires surviving (Door 3 survival rule). */
    public void cancelOnsetOnDeath(UUID victim) {
        ensureLoaded(victim);
        if (onsets.remove(victim) != null) { touch(victim); save(); }
    }

    public void cancelCitizenOnset(UUID citizenId) {
        ensureCitizenLoaded(citizenId);
        if (citizenOnsets.remove(citizenId) != null) { touchCitizen(citizenId); save(); }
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
            Subrace sub = e.getValue().subraceOrVampire();
            if (SubraceLogic.onsetComplete(e.getValue().startedAt(), now,
                    onsetStagesCfg(sub), onsetStageMillisCfg(sub))) {
                onsets.remove(e.getKey());
                exposures.remove(e.getKey());
                touch(e.getKey());
                if (grantSubrace(e.getKey(), sub,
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
            Subrace sub = e.getValue().subraceOrVampire();
            if (SubraceLogic.onsetComplete(e.getValue().startedAt(), now,
                    onsetStagesCfg(sub), onsetStageMillisCfg(sub))) {
                due.add(Map.entry(e.getKey(), e.getValue()));
            }
        }
        return due;
    }

    public void completeCitizenOnset(UUID citizenId) {
        OnsetState onset = citizenOnsets.get(citizenId);
        // 1.4.17: retain the sire past completion (covers onsets that
        // began before the retained-lineage field existed).
        if (onset != null && onset.sire() != null) citizenLineage.put(citizenId, onset.sire());
        citizenOnsets.remove(citizenId);
        citizenExposures.remove(citizenId);
        touchCitizen(citizenId);
        save();
    }

    // ------------------------------------------------------------ blood-ward

    /** A blood drink takes hold: the Blood Demon's water tolerance starts now. */
    public void grantWard(UUID uuid) {
        ensureLoaded(uuid);
        long minutes = plugin.getConfig().getLong("blood-demon.ward-minutes", 5L);
        wardExpiry.put(uuid, SubraceLogic.wardExpiry(System.currentTimeMillis(), minutes));
        touch(uuid);
        save();
    }

    public boolean isWarded(UUID uuid) {
        ensureLoaded(uuid);
        return SubraceLogic.wardActive(System.currentTimeMillis(), wardExpiry.getOrDefault(uuid, 0L));
    }

    public long wardRemainingSeconds(UUID uuid) {
        ensureLoaded(uuid);
        long left = wardExpiry.getOrDefault(uuid, 0L) - System.currentTimeMillis();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    public long wardExpiryOf(UUID uuid) {
        ensureLoaded(uuid);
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

    // ------------------------------------------------------------- morph (1.4.17)

    /** The church-trait/beacon store (morph-churches.yml, shared across both servers). */
    public MorphChurchStore churchStore() {
        return churchStore;
    }

    /** The shape this character takes when morphed (vampire precedence lives in MorphForm). */
    public MorphForm formOf(UUID uuid) {
        if (uuid == null) return null;
        ensureLoaded(uuid);
        return MorphForm.forIdentity(races.get(uuid), getSubrace(uuid));
    }

    /**
     * The disk-aware twin of {@link #formOf}: reads maps when loaded,
     * the record file otherwise (offline founders/sires) — and, the
     * founder-agnostic half, falls through to the CITIZEN identity
     * (the NpcsHook record's race/subrace) when no player identity
     * answers, so an NPC founder's shape resolves exactly as a
     * player's does.
     */
    public MorphForm formOfStored(UUID uuid) {
        if (uuid == null) return null;
        MorphForm form = MorphForm.forIdentity(raceStored(uuid), isVampireStored(uuid), isWerewolfStored(uuid));
        return form != null ? form : citizenFormOf(uuid);
    }

    /** A citizen's shape from their NPCs record (race + carried subrace), or null when unreadable. */
    public MorphForm citizenFormOf(UUID citizenId) {
        if (citizenId == null) return null;
        NpcsHook.CitizenInfo info = plugin.getNpcsHook().citizen(citizenId);
        if (info == null) return null;
        return MorphForm.forIdentity(Race.fromName(info.race()),
                info.alreadyVampire(), info.alreadyWerewolf());
    }

    private Race raceStored(UUID uuid) {
        if (uuid == null) return null;
        if (loadedPlayers.contains(uuid)) return races.get(uuid);
        RaceStore.PlayerRecord rec = store.readPlayer(uuid);
        return rec == null ? null : Race.fromName(rec.race);
    }

    private boolean isVampireStored(UUID uuid) {
        if (uuid == null) return false;
        if (loadedPlayers.contains(uuid)) {
            return subraces.get(uuid) == Subrace.VAMPIRE || races.get(uuid) == Race.VAMPIRE;
        }
        RaceStore.PlayerRecord rec = store.readPlayer(uuid);
        if (rec != null) {
            return Subrace.VAMPIRE == Subrace.fromName(rec.subrace)
                    || Race.VAMPIRE == Race.fromName(rec.race);
        }
        // Founder-agnostic: a citizen's vampirism lives on their NPCs record.
        NpcsHook.CitizenInfo info = plugin.getNpcsHook().citizen(uuid);
        return info != null && info.alreadyVampire();
    }

    private UUID lineageSireStored(UUID uuid) {
        if (uuid == null) return null;
        if (loadedPlayers.contains(uuid)) {
            LineageEntry e = lineage.get(uuid);
            return e == null ? null : e.sire;
        }
        RaceStore.PlayerRecord rec = store.readPlayer(uuid);
        if (rec != null && rec.hasLineage && rec.lineageSire != null) {
            try {
                return UUID.fromString(rec.lineageSire);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        if (rec != null) return null; // a player record with no lineage: no citizen line behind it
        // Founder-agnostic: a citizen's retained lineage sire.
        ensureCitizenLoaded(uuid);
        return citizenLineage.get(uuid);
    }

    /**
     * CHANNEL 1 for citizens: a citizen's one manifestation roll, ever
     * — same pure function, same config chance, stored in the citizen
     * record. Rides the citizen's first races load (creation/onset
     * time). NPC vampires roll for the bat on the same terms; every
     * citizen race rolls for its own shape.
     */
    public boolean rollCitizenManifestation(UUID citizenId) {
        if (citizenId == null || citizenMorphRolled.contains(citizenId)) return false;
        citizenMorphRolled.add(citizenId);
        boolean hit = MorphLogic.manifests(citizenId,
                plugin.getConfig().getDouble("morph.manifestation-chance", 0.07));
        if (hit) {
            citizenMorphUnlocked.add(citizenId);
            citizenMorphSources.put(citizenId, "MANIFESTATION");
        }
        touchCitizen(citizenId);
        return hit;
    }

    /**
     * The citizen bestowal seam: grants a citizen the stored morph
     * unlock through a named channel (the citizen twin of
     * {@link #grantMorphUnlock} — the write an NPCs-driven citizen
     * rite lands through). Returns true when newly granted.
     */
    public boolean grantCitizenMorphUnlock(UUID citizenId, String source) {
        if (citizenId == null) return false;
        ensureCitizenLoaded(citizenId);
        if (citizenMorphUnlocked.contains(citizenId)) return false;
        citizenMorphUnlocked.add(citizenId);
        citizenMorphRolled.add(citizenId);
        if (source != null) citizenMorphSources.put(citizenId, source);
        touchCitizen(citizenId);
        save();
        return true;
    }

    /** Does this character have a recorded lineage sire? (The denial messaging's line test.) */
    public boolean hasLineageSire(UUID uuid) {
        return lineageSireStored(uuid) != null;
    }

    /** A citizen's stored morph unlock (their own record only — the founder read). */
    public boolean citizenMorphUnlocked(UUID citizenId) {
        if (citizenId == null) return false;
        ensureCitizenLoaded(citizenId);
        return citizenMorphUnlocked.contains(citizenId);
    }

    /**
     * The vampire lineage channel as a LIVE check (channel 3): true
     * when the character's recorded sire currently HOLDS the bat — by
     * their own stored grant, or by their own sire line in turn.
     * Recomputed on every call (never snapshotted); the visited set
     * keeps a malformed cycle from looping. The line gates the BAT
     * specifically (per-form model) — no other form travels by blood.
     */
    private boolean sireLineHolds(UUID uuid, Set<UUID> seen) {
        if (!isVampireStored(uuid)) return false;
        UUID sire = lineageSireStored(uuid);
        if (sire == null || !seen.add(sire)) return false;
        return MorphLogic.formAccessible(hasFormStored(sire, MorphForm.BAT), MorphForm.BAT,
                isVampireStored(sire), sireLineHolds(sire, seen));
    }

    /** The live sire-line read (the bat, through any depth of holding sires). */
    public boolean sireLineHolds(UUID uuid) {
        return uuid != null && sireLineHolds(uuid, new HashSet<>());
    }

    /**
     * THE per-form held read (disk-aware): does this character HOLD
     * this form — a stored grant through any channel? Tyler holds the
     * BAT by settled grant. Citizens hold only their native form,
     * through their citizen record.
     */
    public boolean hasFormStored(UUID uuid, MorphForm form) {
        if (uuid == null || form == null) return false;
        if (SubraceLogic.TYLER_UUID.equals(uuid.toString()) && form == MorphForm.BAT) return true;
        if (loadedPlayers.contains(uuid)) {
            Map<MorphForm, String> grants = morphForms.get(uuid);
            return grants != null && grants.containsKey(form);
        }
        RaceStore.PlayerRecord rec = store.readPlayer(uuid);
        if (rec != null) return rec.morphForms.containsKey(form.name());
        ensureCitizenLoaded(uuid);
        return citizenMorphUnlocked.contains(uuid) && citizenFormOf(uuid) == form;
    }

    /** Every form this character holds (stored grants; Tyler's bat included). */
    public Set<MorphForm> formsHeld(UUID uuid) {
        Set<MorphForm> out = EnumSet.noneOf(MorphForm.class);
        if (uuid == null) return out;
        ensureLoaded(uuid);
        Map<MorphForm, String> grants = morphForms.get(uuid);
        if (grants != null) out.addAll(grants.keySet());
        if (SubraceLogic.TYLER_UUID.equals(uuid.toString())) out.add(MorphForm.BAT);
        return out;
    }

    /** Which channel granted this form (MANIFESTATION / RITE / MENTOR / ...), or null. */
    public String morphSourceOf(UUID uuid, MorphForm form) {
        if (uuid == null || form == null) return null;
        if (SubraceLogic.TYLER_UUID.equals(uuid.toString()) && form == MorphForm.BAT) return "GRANT";
        ensureLoaded(uuid);
        Map<MorphForm, String> grants = morphForms.get(uuid);
        return grants == null ? null : grants.get(form);
    }

    /** Per-form access: a held grant, the bat by live sire line, or the wolf by the carried curse itself. */
    public boolean formAccessible(UUID uuid, MorphForm form) {
        if (uuid == null || form == null) return false;
        return MorphLogic.formAccessible(hasFormStored(uuid, form), form,
                isVampireStored(uuid), sireLineHolds(uuid), isWerewolfStored(uuid));
    }

    /** The base race's own form (a vampire's SECOND native form; the bat is separate). */
    public MorphForm baseFormOf(UUID uuid) {
        return MorphForm.baseForm(raceStored(uuid));
    }

    /**
     * The form plain /morph takes (MorphLogic.defaultFormPick):
     * a vampire's bat first, then last-used, then native, then any.
     */
    public MorphForm defaultForm(UUID uuid) {
        if (uuid == null) return null;
        ensureLoaded(uuid);
        return MorphLogic.defaultFormPick(isVampireStored(uuid), formAccessible(uuid, MorphForm.BAT),
                isWerewolfStored(uuid),
                morphLastForms.get(uuid), formsHeld(uuid), baseFormOf(uuid));
    }

    /** THE morph gate read: the character has a default form to take. No cooldown exists to consult. */
    public boolean canMorph(UUID uuid) {
        return defaultForm(uuid) != null;
    }

    /** Per-form gate read for /morph <form>. */
    public boolean canMorphForm(UUID uuid, MorphForm form) {
        return formAccessible(uuid, form);
    }

    public boolean morphUsed(UUID uuid) {
        ensureLoaded(uuid);
        return morphUsed.contains(uuid);
    }

    /**
     * The armor stow standing in the record (1.4.21): a defensive copy
     * of the four pieces (ArmorStowLogic.Slot order), or null when no
     * stow stands. The stow is the morph's promise that the armor
     * comes back — it survives relog, restart and death because it
     * lives here, in the persisted record, not in the session.
     */
    public ItemStack[] stowedArmorOf(UUID uuid) {
        ensureLoaded(uuid);
        ItemStack[] stow = morphStowedArmor.get(uuid);
        if (stow == null) return null;
        ItemStack[] copy = new ItemStack[stow.length];
        for (int i = 0; i < stow.length; i++) copy[i] = stow[i] == null ? null : stow[i].clone();
        return copy;
    }

    /**
     * Writes (or clears, with null / an all-empty set) the armor stow
     * and marks the record dirty — the caller saves, so the write
     * lands in the same breath as the slot change it belongs to.
     */
    public void setStowedArmor(UUID uuid, ItemStack[] pieces) {
        ensureLoaded(uuid);
        List<ItemStack> fixed = ArmorStowLogic.fixed(
                pieces == null ? null : java.util.Arrays.asList(pieces));
        if (!ArmorStowLogic.hasAny(fixed)) {
            if (morphStowedArmor.remove(uuid) != null) touch(uuid);
            return;
        }
        ItemStack[] copy = new ItemStack[ArmorStowLogic.SLOT_COUNT];
        for (int i = 0; i < copy.length; i++) {
            ItemStack piece = fixed.get(i);
            copy[i] = piece == null ? null : piece.clone();
        }
        morphStowedArmor.put(uuid, copy);
        touch(uuid);
    }

    /** A morph was taken: the omen stops, and the form becomes the last-used default candidate. */
    public void markMorphUsed(UUID uuid, MorphForm form) {
        ensureLoaded(uuid);
        boolean changed = morphUsed.add(uuid);
        if (form != null && morphLastForms.put(uuid, form) != form) changed = true;
        if (changed) {
            touch(uuid);
            save();
        }
    }

    /**
     * THE ONE WRITE every unlock channel lands through (all twelve):
     * grants FORM to the character with the channel as provenance.
     * The first channel to grant a form keeps the provenance. Returns
     * true when this call newly granted.
     */
    public boolean grantForm(UUID uuid, MorphForm form, String source) {
        if (uuid == null || form == null) return false;
        ensureLoaded(uuid);
        Map<MorphForm, String> grants = morphForms.computeIfAbsent(uuid, k -> new EnumMap<>(MorphForm.class));
        if (grants.containsKey(form)) return false;
        grants.put(form, source == null ? "GRANT" : source);
        touch(uuid);
        save();
        return true;
    }

    /**
     * The unnamed grant (admin / tournament boon without a named
     * form): the character's default grant form — the bat for a
     * vampire, else the base form.
     */
    public boolean grantMorphUnlock(UUID uuid, String source) {
        if (uuid == null) return false;
        MorphForm form = isVampireStored(uuid) ? MorphForm.BAT
                : isWerewolfStored(uuid) ? MorphForm.WOLF : baseFormOf(uuid);
        return form != null && grantForm(uuid, form, source);
    }

    /**
     * CHANNEL 1 — MANIFESTATION, the base form: the character's one
     * race roll, ever (at race-set, or first login for existing
     * characters). Pure function of the UUID; stored immediately.
     */
    public boolean rollBaseManifestation(UUID uuid) {
        if (uuid == null || morphRolled.contains(uuid)) return false;
        morphRolled.add(uuid);
        MorphForm base = baseFormOf(uuid);
        boolean hit = base != null && MorphLogic.manifests(uuid,
                plugin.getConfig().getDouble("morph.manifestation-chance", 0.07));
        if (hit) grantForm(uuid, base, "MANIFESTATION");
        touch(uuid);
        return hit;
    }

    /**
     * CHANNEL 1 — MANIFESTATION, the bat: the turning roll, its own
     * one-roll-ever, INDEPENDENT of the base roll (salted function —
     * a vampire can be born with either, both, or neither).
     */
    public boolean rollBatManifestation(UUID uuid) {
        if (uuid == null || morphBatRolled.contains(uuid)) return false;
        morphBatRolled.add(uuid);
        boolean hit = MorphLogic.manifestsBat(uuid,
                plugin.getConfig().getDouble("morph.manifestation-chance", 0.07));
        if (hit) grantForm(uuid, MorphForm.BAT, "MANIFESTATION");
        touch(uuid);
        return hit;
    }

    /**
     * CHANNEL 1 — MANIFESTATION, the wolf: the werewolf turning roll,
     * its own one-roll-ever, INDEPENDENT of the base and bat rolls
     * (third salt — a character can be born with any combination).
     */
    public boolean rollWolfManifestation(UUID uuid) {
        if (uuid == null || morphWolfRolled.contains(uuid)) return false;
        morphWolfRolled.add(uuid);
        boolean hit = MorphLogic.manifestsWolf(uuid,
                plugin.getConfig().getDouble("morph.manifestation-chance", 0.07));
        if (hit) grantForm(uuid, MorphForm.WOLF, "MANIFESTATION");
        touch(uuid);
        return hit;
    }

    /**
     * Per-record morph settling at load: (a) TYLER'S GRANT — settled
     * law (channel 5): the BAT outright, as a data fact in his record;
     * (b) the first-login rolls for existing characters — the base
     * roll for anyone with a race, the bat roll for any vampire —
     * each once, ever.
     */
    private void settleMorphState(UUID uuid) {
        boolean changed = false;
        if (SubraceLogic.TYLER_UUID.equals(uuid.toString())) {
            Map<MorphForm, String> grants = morphForms.computeIfAbsent(uuid, k -> new EnumMap<>(MorphForm.class));
            if (!grants.containsKey(MorphForm.BAT)) {
                grants.put(MorphForm.BAT, "GRANT");
                plugin.getLogger().info("Morph grant (settled): " + uuid
                        + " holds the Bat outright — the founder's grant (channel 5).");
                changed = true;
            }
        }
        if (!morphRolled.contains(uuid) && races.get(uuid) != null) {
            rollBaseManifestation(uuid);
            changed = true;
        }
        if (!morphBatRolled.contains(uuid) && isVampire(uuid)) {
            rollBatManifestation(uuid);
            changed = true;
        }
        if (!morphWolfRolled.contains(uuid) && isWerewolf(uuid)) {
            rollWolfManifestation(uuid);
            changed = true;
        }
        if (changed) {
            touch(uuid);
            flushPlayer(uuid);
        }
    }

    // ------------------------------------------------- avenues (1.4.17 expansion)

    private boolean avenueEnabled(String name) {
        return plugin.getConfig().getBoolean("morph.avenues." + name + ".enabled", true);
    }

    /** A character's teachable form: their native form if held, else their default form. */
    public MorphForm teachableForm(UUID uuid) {
        MorphForm base = baseFormOf(uuid);
        if (base != null && hasFormStored(uuid, base)) return base;
        if (isVampireStored(uuid) && hasFormStored(uuid, MorphForm.BAT)) return MorphForm.BAT;
        return defaultForm(uuid);
    }

    /** MENTORSHIP decision for a teacher -> target pair (the form is the teacher's teachable form). */
    public AvenueLogic.TeachDecision teachDecisionFor(UUID teacher, UUID target) {
        MorphForm form = teacher == null ? null : teachableForm(teacher);
        long readyAt = teacher == null ? 0L : morphTeachReadyAt.getOrDefault(teacher, 0L);
        return AvenueLogic.teachDecision(avenueEnabled("mentorship"),
                teacher != null && teacher.equals(target), form != null,
                target != null && form != null && hasFormStored(target, form),
                System.currentTimeMillis() >= readyAt);
    }

    /** MENTORSHIP lands: the target gains the teacher's teachable form; the TEACHER pays the cooldown. */
    public MorphForm applyTeach(UUID teacher, UUID target) {
        MorphForm form = teachableForm(teacher);
        if (form == null || !grantForm(target, form, "MENTOR")) return null;
        long days = plugin.getConfig().getLong("morph.avenues.mentorship.teacher-cooldown-days", 7L);
        morphTeachReadyAt.put(teacher, System.currentTimeMillis() + Math.max(0L, days) * 86_400_000L);
        touch(teacher);
        save();
        return form;
    }

    /** NPC MENTORS: the open-petition state (races-side; citizens deciding is NPCs-plugin follow-up). */
    public void openPetition(UUID uuid) {
        ensureLoaded(uuid);
        morphPetitions.put(uuid, System.currentTimeMillis());
        touch(uuid);
        save();
    }

    public boolean hasOpenPetition(UUID uuid) {
        if (uuid == null) return false;
        ensureLoaded(uuid);
        return morphPetitions.containsKey(uuid);
    }

    public void clearPetition(UUID uuid) {
        if (uuid == null) return;
        ensureLoaded(uuid);
        if (morphPetitions.remove(uuid) != null) {
            touch(uuid);
            save();
        }
    }

    /** NPC MENTORS decision for a citizen -> petitioner pair. */
    public AvenueLogic.InitiateDecision initiateDecisionFor(UUID citizenId, UUID target) {
        MorphForm form = citizenFormOf(citizenId);
        long readyAt = citizenTeachReadyAt.getOrDefault(citizenId, 0L);
        return AvenueLogic.initiateDecision(avenueEnabled("npc-mentors"),
                form != null && citizenMorphUnlocked(citizenId),
                target != null && form != null && hasFormStored(target, form),
                System.currentTimeMillis() >= readyAt);
    }

    /**
     * NPC MENTORS lands (the seam the NPCs plugin drives when a
     * citizen initiates): the petitioner gains the citizen's native
     * form; the CITIZEN pays the teacher cooldown.
     */
    public MorphForm applyInitiate(UUID citizenId, UUID target) {
        MorphForm form = citizenFormOf(citizenId);
        if (form == null || !grantForm(target, form, "MENTOR_NPC")) return null;
        long days = plugin.getConfig().getLong("morph.avenues.npc-mentors.teacher-cooldown-days", 7L);
        citizenTeachReadyAt.put(citizenId, System.currentTimeMillis() + Math.max(0L, days) * 86_400_000L);
        touchCitizen(citizenId);
        save();
        clearPetition(target);
        return form;
    }

    /** FACTION HONOR decision (leadership read through the Factions hook; treasury cost is follow-up). */
    public AvenueLogic.HonorDecision honorDecisionFor(UUID leader, UUID target) {
        MorphForm form = leader == null ? null : teachableForm(leader);
        return AvenueLogic.honorDecision(avenueEnabled("faction-honor"),
                leader != null && target != null && plugin.getFactionsHook().isFactionLeader(leader, target),
                form != null, target != null && form != null && hasFormStored(target, form));
    }

    /** FACTION HONOR lands: the member gains the leader's teachable form as an honor. */
    public MorphForm applyHonor(UUID leader, UUID target) {
        MorphForm form = teachableForm(leader);
        if (form == null || !grantForm(target, form, "HONOR")) return null;
        return form;
    }

    /** THE DEEP DRINK decision for a drinker -> target pair. */
    public AvenueLogic.DeepDrinkDecision deepDrinkDecisionFor(UUID drinker, UUID target) {
        return AvenueLogic.deepDrinkDecision(avenueEnabled("deep-drink"),
                drinker != null && hasFormStored(drinker, MorphForm.BAT),
                target != null && isVampireStored(target),
                target != null && hasFormStored(target, MorphForm.BAT),
                target != null && target.equals(lineageSireStored(drinker)),
                drinker != null && inBloodDebt(drinker));
    }

    /** Blood debt: a failed deep drink's consequence horizon. */
    public boolean inBloodDebt(UUID uuid) {
        ensureLoaded(uuid);
        Long until = morphDebts.get(uuid);
        return until != null && System.currentTimeMillis() < until;
    }

    /**
     * THE DEEP DRINK resolves: success grants the bat (DEEP_DRINK);
     * failure lays a blood debt — the drinker is weakened and barred
     * from another deep drink for the config horizon. Returns the form
     * on success, null on failure.
     */
    public MorphForm applyDeepDrink(UUID drinker, boolean success) {
        if (success) {
            return grantForm(drinker, MorphForm.BAT, "DEEP_DRINK") ? MorphForm.BAT : null;
        }
        long hours = plugin.getConfig().getLong("morph.avenues.deep-drink.debt-hours", 24L);
        morphDebts.put(drinker, System.currentTimeMillis() + Math.max(0L, hours) * 3_600_000L);
        touch(drinker);
        save();
        return null;
    }

    /** The deep-drink success roll (config chance; runtime randomness — the OUTCOME is what's stored). */
    public boolean deepDrinkRolls() {
        double chance = plugin.getConfig().getDouble("morph.avenues.deep-drink.chance", 0.25);
        return java.util.concurrent.ThreadLocalRandom.current().nextDouble() < chance;
    }

    /** THEMATIC FEATS: the quiet counters (persisted per player). */
    public long featProgress(UUID uuid, String key) {
        if (uuid == null || key == null) return 0L;
        ensureLoaded(uuid);
        Map<String, Long> feats = morphFeatProgress.get(uuid);
        return feats == null ? 0L : feats.getOrDefault(key, 0L);
    }

    /** Adds feat progress; returns the new total. The completion grant is the caller's (MorphManager). */
    public long addFeatProgress(UUID uuid, String key, long delta) {
        if (uuid == null || key == null || delta == 0L) return featProgress(uuid, key);
        ensureLoaded(uuid);
        Map<String, Long> feats = morphFeatProgress.computeIfAbsent(uuid, k -> new HashMap<>());
        long total = feats.getOrDefault(key, 0L) + delta;
        feats.put(key, total);
        touch(uuid);
        save();
        return total;
    }

    /** Config-defined sites for an avenue root (wild-sites / pilgrimage): form -> world,x,y,z,radius. */
    public List<AvenueLogic.Site> avenueSites(String root) {
        List<AvenueLogic.Site> out = new ArrayList<>();
        org.bukkit.configuration.ConfigurationSection sec =
                plugin.getConfig().getConfigurationSection("morph.avenues." + root + ".sites");
        if (sec == null) return out;
        for (String key : sec.getKeys(false)) {
            MorphForm form = MorphForm.fromName(key);
            if (form == null) continue;
            org.bukkit.configuration.ConfigurationSection site = sec.getConfigurationSection(key);
            if (site == null) continue;
            String world = site.getString("world");
            if (world == null) continue;
            out.add(new AvenueLogic.Site(form, world,
                    site.getDouble("x"), site.getDouble("y"), site.getDouble("z"),
                    site.getDouble("radius", 6.0)));
        }
        return out;
    }

    // ------------------------------------------ founder gate + designation

    /**
     * THE FOUNDER GATE (Tyler's narrowing, 2026-12-03): may this
     * founder's church TEACH — designate a trait, and bestow through
     * the rite? Player founders: always. NPC-citizen founders: only
     * when their faction is NPC-led (a player faction's religious
     * landscape stays under player control). A founder with neither a
     * player record nor a citizen record is unverifiable and fails
     * CLOSED, as does any unreadable step of the citizen chain.
     * Citizens' personal rolls and sire lines are NOT gated — only
     * church-founding is.
     */
    public boolean founderMayTeach(UUID founderId) {
        if (founderId == null) return false;
        NpcsHook.CitizenInfo info = plugin.getNpcsHook().citizen(founderId);
        if (info != null && info.isCitizen()) {
            return MorphLogic.founderGatePermits(true, citizenFactionNpcLed(founderId, info));
        }
        // A player founder (Tyler included) always has a player record.
        return loadedPlayers.contains(founderId) || store.playerFile(founderId).exists()
                || SubraceLogic.TYLER_UUID.equals(founderId.toString());
    }

    /**
     * Is this citizen's faction NPC-led? The chain, all live reads:
     * the citizen's faction (their NPCs owner record — ownerType
     * FACTION + ownerId, the NPCs plugin's own membership fact; the
     * Factions membership read as fallback) -> the faction's leader
     * (Factions byId -> leader()) -> the leader is a CITIZEN (the
     * NPCs record). Any unreadable step answers false (fail closed).
     */
    private boolean citizenFactionNpcLed(UUID citizenId, NpcsHook.CitizenInfo info) {
        UUID factionId = null;
        if (info != null && "FACTION".equalsIgnoreCase(info.ownerType())) {
            try {
                factionId = UUID.fromString(info.ownerId().trim());
            } catch (IllegalArgumentException | NullPointerException ignored) {
                factionId = null;
            }
        }
        if (factionId == null) factionId = plugin.getFactionsHook().factionIdOf(citizenId);
        if (factionId == null) return false;
        UUID leader = plugin.getFactionsHook().factionLeaderOf(factionId);
        if (leader == null) return false;
        NpcsHook.CitizenInfo leaderInfo = plugin.getNpcsHook().citizen(leader);
        return leaderInfo != null && leaderInfo.isCitizen();
    }

    /**
     * THE DESIGNATION SEAM — the one gated path every trait
     * designation flows through (the /morph consecrate command
     * for player founders; the NPCs plugin, when it drives citizen
     * founders, resolves this same method reflectively). The church is
     * read through the FaithHook (its founder must BE the designator),
     * the decision is MorphLogic.designateDecision over live reads —
     * form held, unlock held, founder gate — and only an OK writes
     * the trait. Returns the decision for the caller's messaging.
     */
    public MorphLogic.DesignateDecision designateChurchTrait(String religionId, UUID founderId,
                                                               MorphForm form) {
        FaithHook.ReligionInfo info = plugin.getFaithHook().religionInfo(religionId);
        UUID founder = null;
        if (info != null && info.founderId() != null && !info.founderId().isBlank()) {
            try {
                founder = UUID.fromString(info.founderId().trim());
            } catch (IllegalArgumentException ignored) {
                founder = null;
            }
        }
        boolean isFounder = founder != null && founder.equals(founderId);
        // Per-form: the founder designates a form they personally HOLD.
        MorphLogic.DesignateDecision decision = MorphLogic.designateDecision(
                isFounder, form != null, form != null && hasFormStored(founderId, form),
                !isFounder || founderMayTeach(founderId));
        if (decision == MorphLogic.DesignateDecision.OK) {
            churchStore.designate(religionId, form, founderId);
        }
        return decision;
    }

    /** The player's personal church-beacon master toggle (stored override, else the config default). */
    public boolean beaconToggleOn(UUID uuid) {
        ensureLoaded(uuid);
        Boolean stored = morphBeaconToggles.get(uuid);
        return stored != null ? stored
                : plugin.getConfig().getBoolean("morph.beacons.default-on", true);
    }

    public void setBeaconToggle(UUID uuid, boolean on) {
        ensureLoaded(uuid);
        morphBeaconToggles.put(uuid, on);
        touch(uuid);
        save();
    }

    // ------------------------------------------- NPC seam (1.4.17)

    /**
     * THE MORPH SEAM for Argutus NPCs — the exact reflective reads the
     * NPCs plugin resolves (the hasRace(UUID) pattern: public methods
     * on RaceManager, one read behind each, null-safe):
     *   public boolean isMorphed(UUID)        — the player is in form now
     *   public String morphFormOf(UUID)       — the form's name ("BAT", "IRON_GOLEM", ...), null when not morphed
     *   public boolean morphReadsHostile(UUID) — the form is a hostile presence (Blaze/Hoglin) to guards
     * Morph state is runtime (MorphManager); these delegate to it and
     * answer "not morphed" before it is wired.
     */
    public boolean isMorphed(UUID uuid) {
        MorphManager mm = plugin.getMorphManager();
        return uuid != null && mm != null && mm.isMorphed(uuid);
    }

    /** The live form of a morphed player (seam twin of {@link #isMorphed}); null when not morphed. */
    public String morphFormOf(UUID uuid) {
        MorphManager mm = plugin.getMorphManager();
        MorphForm form = (uuid == null || mm == null) ? null : mm.activeForm(uuid);
        return form == null ? null : form.name();
    }

    /**
     * The guard read: a morphed player whose shape is a hostile presence
     * (Blaze/Hoglin/Skeleton — plus, 1.4.23, a full-moon FORCED wolf:
     * the same seam, gated on the forced state).
     */
    public boolean morphReadsHostile(UUID uuid) {
        MorphManager mm = plugin.getMorphManager();
        return mm != null && MorphLogic.readsHostile(mm.activeForm(uuid), isWolfForced(uuid));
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
        removeModifier(player, Attribute.MAX_HEALTH, keyHealth);
        removeModifier(player, Attribute.MOVEMENT_SPEED, keySpeed);
        removeModifier(player, Attribute.LUCK, keyLuck);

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
                addModifier(player, Attribute.MAX_HEALTH, keyHealth, health, AttributeModifier.Operation.ADD_NUMBER);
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
                addModifier(player, Attribute.MOVEMENT_SPEED, keySpeed,
                        SpeedCap.clampRacesSpeedModifier(speedModifier,
                                cfg.getDouble("attributes.movement-speed-cap", 0.10)),
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            }
            if (race == Race.HALFLING) {
                addModifier(player, Attribute.LUCK, keyLuck,
                        cfg.getDouble("attributes.halfling-luck", 1.0),
                        AttributeModifier.Operation.ADD_NUMBER);
            }
        }

        // HEIGHT (1.4.16, Tyler's ruling 2026-12-03): per-race character
        // scale, written as the SCALE attribute's BASE value — never a
        // modifier, so nothing stacks, and a player with no race resolves
        // to exactly 1.0 (the race-removal reset). Vanilla derives the
        // hitbox, eye height and nameplate offset from scale itself; step
        // height, gravity and interaction ranges are SEPARATE attributes
        // and are deliberately not written here. The mapping and the
        // config fallback live in RaceScale (unit-tested headless).
        AttributeInstance scaleAttr = player.getAttribute(Attribute.SCALE);
        if (scaleAttr != null) {
            double configured = race == null ? Double.NaN
                    : plugin.getConfig().getDouble(
                            "heights." + race.name().toLowerCase(Locale.ROOT), Double.NaN);
            scaleAttr.setBaseValue(RaceScale.resolve(race, configured));
        }

        AttributeInstance maxHealth = player.getAttribute(Attribute.MAX_HEALTH);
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
            loadPlayerFresh(p.getUniqueId());
            applyAttributes(p);
            updateTabPrefix(p);
        }
    }
}
