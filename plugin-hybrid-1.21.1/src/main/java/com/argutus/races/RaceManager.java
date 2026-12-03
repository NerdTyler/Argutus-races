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
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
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

    /** A consented turning in progress: who sired it, and when it takes hold. */
    public record PendingTurning(UUID sire, long completesAt) {}

    /**
     * A turning offer waiting on the target's answer (runtime only).
     * The id is a per-instance sequence number (1.4.11, NEW-1): two
     * offers from the same sire are different offers, and the turning
     * prompt's close-decline is keyed to the instance it presented —
     * never to the sire alone.
     */
    public record TurningOffer(UUID sire, long expiresAt, long id) {}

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

    /** A Door 3 accidental onset in progress: the feeder, and when the sickness took root. */
    public record OnsetState(UUID sire, long startedAt) {}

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
    private final Map<UUID, Long> wardExpiry = new HashMap<>();
    private final Map<UUID, PendingTurning> pendingTurnings = new HashMap<>();
    private final Map<UUID, OnsetState> onsets = new HashMap<>();            // players, persisted
    private final Map<UUID, List<Long>> exposures = new HashMap<>(); // players, persisted
    private final Map<UUID, OnsetState> citizenOnsets = new HashMap<>();     // citizens, persisted
    private final Map<UUID, List<Long>> citizenExposures = new HashMap<>();
    private final Map<UUID, LineageEntry> lineage = new HashMap<>();
    private final Set<UUID> vampireHistory = new HashSet<>();   // ever carried VAMPIRE (persisted)
    private final Map<UUID, Integer> relapseStages = new HashMap<>(); // runtime cache of Faith's stage
    private final Set<UUID> pendingBaseChoice = new HashSet<>();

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
    }

    private void ensureLoaded(UUID uuid) {
        if (uuid != null && !loadedPlayers.contains(uuid)) loadPlayerFresh(uuid);
    }

    private void loadCitizenFresh(UUID cid) {
        citizenOnsets.remove(cid);
        citizenExposures.remove(cid);
        loadedCitizens.add(cid);
        RaceStore.CitizenRecord rec = store.readCitizen(cid);
        if (rec == null) return;
        if (rec.sire != null && rec.started > 0) {
            try {
                citizenOnsets.put(cid, new OnsetState(UUID.fromString(rec.sire), rec.started));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.exposureTimes != null && !rec.exposureTimes.isEmpty()) {
            citizenExposures.put(cid, new ArrayList<>(rec.exposureTimes));
        }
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
        if (sub == Subrace.VAMPIRE) vampireHistory.add(uuid);
        if (rec.vampireSince > 0) {
            vampireSince.put(uuid, rec.vampireSince);
            vampireHistory.add(uuid);
        }
        if (rec.wardUntil > 0) wardExpiry.put(uuid, rec.wardUntil);
        if (rec.turningSire != null && rec.turningCompletes > 0) {
            try {
                pendingTurnings.put(uuid, new PendingTurning(UUID.fromString(rec.turningSire), rec.turningCompletes));
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (rec.baseChoicePending) pendingBaseChoice.add(uuid);
        if (rec.onsetSire != null && rec.onsetStarted > 0) {
            try {
                onsets.put(uuid, new OnsetState(UUID.fromString(rec.onsetSire), rec.onsetStarted));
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
    }

    private RaceStore.PlayerRecord recordFromMaps(UUID uuid) {
        RaceStore.PlayerRecord rec = new RaceStore.PlayerRecord();
        Race race = races.get(uuid);
        rec.race = race == null ? null : race.name();
        rec.kit = kits.getOrDefault(uuid, false);
        Subrace sub = subraces.get(uuid);
        rec.subrace = sub == null ? null : sub.name();
        rec.vampireHistory = vampireHistory.contains(uuid);
        rec.vampireSince = vampireSince.getOrDefault(uuid, 0L);
        rec.wardUntil = wardExpiry.getOrDefault(uuid, 0L);
        PendingTurning turning = pendingTurnings.get(uuid);
        if (turning != null) {
            rec.turningSire = turning.sire().toString();
            rec.turningCompletes = turning.completesAt();
        }
        rec.baseChoicePending = pendingBaseChoice.contains(uuid);
        OnsetState onset = onsets.get(uuid);
        if (onset != null) {
            rec.onsetSire = onset.sire().toString();
            rec.onsetStarted = onset.startedAt();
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
        return rec;
    }

    private RaceStore.CitizenRecord citizenRecordFromMaps(UUID cid) {
        RaceStore.CitizenRecord rec = new RaceStore.CitizenRecord();
        OnsetState onset = citizenOnsets.get(cid);
        if (onset != null) {
            rec.sire = onset.sire().toString();
            rec.started = onset.startedAt();
        }
        List<Long> exp = citizenExposures.get(cid);
        if (exp != null) rec.exposureTimes = new ArrayList<>(exp);
        return rec;
    }

    private void evictPlayer(UUID uuid) {
        races.remove(uuid);
        kits.remove(uuid);
        subraces.remove(uuid);
        vampireSince.remove(uuid);
        wardExpiry.remove(uuid);
        pendingTurnings.remove(uuid);
        onsets.remove(uuid);
        exposures.remove(uuid);
        lineage.remove(uuid);
        vampireHistory.remove(uuid);
        pendingBaseChoice.remove(uuid);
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
        return id == null ? null : Race.fromName(id);
    }

    public String effectiveRaceId(UUID uuid) {
        Race r = getEffectiveRace(uuid);
        return r == null ? null : r.name().toLowerCase(Locale.ROOT);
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
        if (subrace == null || subraces.containsKey(uuid)) return false;
        touch(uuid);
        subraces.put(uuid, subrace);
        if (subrace == Subrace.VAMPIRE) {
            vampireHistory.add(uuid);
            vampireSince.put(uuid, System.currentTimeMillis());
            if (sire != null) {
                lineage.put(uuid, new LineageEntry(sire, System.currentTimeMillis(), false, accidental,
                        SubraceLogic.ritualLineage(source), SubraceLogic.bestowedLineage(source)));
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
        if (recipient == null || sire == null) return false;
        ensureLoaded(recipient);
        Player sirePlayer = Bukkit.getPlayer(sire);
        int cost = plugin.getConfig().getInt("subrace.turning.sire-hunger-cost", 4);
        boolean sireCanPay = sirePlayer != null
                && SubraceLogic.sireCanPay(sirePlayer.getFoodLevel(), cost);
        boolean blessed = plugin.getFaithHook().blessingBlocksTurning(recipient);
        if (SubraceLogic.bestowalDecision(isVampire(recipient), getRace(recipient) != null,
                pendingTurnings.containsKey(recipient), blessed, sireCanPay)
                != SubraceLogic.BestowalDecision.GRANT) {
            return false;
        }
        sirePlayer.setFoodLevel(SubraceLogic.foodAfterTurningCost(sirePlayer.getFoodLevel(), cost));
        stampSireCooldown(sire);
        return grantSubrace(recipient, Subrace.VAMPIRE, SubraceLogic.GrantSource.BESTOWAL, sire);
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
        ensureLoaded(uuid);
        boolean hadOnset = onsets.remove(uuid) != null;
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
        return vampireHistory.contains(uuid) || lineage.containsKey(uuid);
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
        TurningOffer offer = new TurningOffer(sire, expiresAt, ++offerSequence);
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
        ensureLoaded(target);
        pendingTurnings.put(target, new PendingTurning(sire, completesAt));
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
        ensureLoaded(victim);
        return SubraceLogic.countFeedingsInWindow(exposures.get(victim),
                System.currentTimeMillis(), accidentalWindowMillis());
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
        if (isVampire(victim) || onsets.containsKey(victim)) return false;
        onsets.put(victim, new OnsetState(sire, System.currentTimeMillis()));
        touch(victim);
        save();
        return true;
    }

    public boolean beginCitizenOnset(UUID citizenId, UUID sire) {
        ensureCitizenLoaded(citizenId);
        if (citizenOnsets.containsKey(citizenId)) return false;
        citizenOnsets.put(citizenId, new OnsetState(sire, System.currentTimeMillis()));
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
                onsetStagesCfg(), onsetStageMillisCfg());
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
            if (SubraceLogic.onsetComplete(e.getValue().startedAt(), now, onsetStagesCfg(), onsetStageMillisCfg())) {
                onsets.remove(e.getKey());
                exposures.remove(e.getKey());
                touch(e.getKey());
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

        // HEIGHT (1.4.16, Tyler's ruling 2026-12-03): per-race character
        // scale, written as the SCALE attribute's BASE value — never a
        // modifier, so nothing stacks, and a player with no race resolves
        // to exactly 1.0 (the race-removal reset). Vanilla derives the
        // hitbox, eye height and nameplate offset from scale itself; step
        // height, gravity and interaction ranges are SEPARATE attributes
        // and are deliberately not written here. The mapping and the
        // config fallback live in RaceScale (unit-tested headless).
        AttributeInstance scaleAttr = player.getAttribute(Attribute.GENERIC_SCALE);
        if (scaleAttr != null) {
            double configured = race == null ? Double.NaN
                    : plugin.getConfig().getDouble(
                            "heights." + race.name().toLowerCase(Locale.ROOT), Double.NaN);
            scaleAttr.setBaseValue(RaceScale.resolve(race, configured));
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
            loadPlayerFresh(p.getUniqueId());
            applyAttributes(p);
            updateTabPrefix(p);
        }
    }
}
