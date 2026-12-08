package com.argutus.races;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Per-player persistence for ArgutusRaces (1.4.5 — audit CRIT-1 fix,
 * 2026-11-28). Replaces the single shared players.yml, which each
 * server loaded ONCE at boot and rewrote WHOLE from its own memory on
 * every change: the other server's next unrelated save reverted picks
 * made here and DELETED players it had never loaded.
 *
 * The replacement is the proven ArgutusCore 1.4.0 pattern: one file
 * per player (players/&lt;uuid&gt;.yml in the plugin data folder — the
 * hybrid data folder is the shared master, exactly as with Core's
 * players/ directory), read FRESH from disk on join/first touch and
 * written back only by the server that has the record loaded, only
 * when it changed. Offline players' files are never rewritten, which
 * is what makes the shared directory safe. NPC citizen onset state
 * gets the same treatment in citizens/&lt;uuid&gt;.yml (citizens have
 * no join event, so their files are keyed per citizen instead).
 *
 * This class is pure file/YAML work (no live Bukkit state) so the
 * storage contract — round-trip, migration, cross-server simulation —
 * is unit-testable.
 */
public class RaceStore {

    /** One player's full persisted record — every field of the legacy players.yml section, plus the lineage entry keyed by this player as progeny. */
    public static final class PlayerRecord {
        public String race;
        public boolean kit;
        public String subrace;
        public boolean vampireHistory;
        public boolean werewolfHistory;
        public long vampireSince;
        public long werewolfSince;
        public long wardUntil;
        public String turningSire;
        public long turningCompletes;
        /** The subrace a pending turning grants on completion (1.4.23); null/absent = VAMPIRE (the pre-1.4.23 shape). */
        public String turningSubrace;
        public boolean baseChoicePending;
        public String onsetSire;
        public long onsetStarted;
        /** The subrace a staged onset grants on completion (1.4.23); null/absent = VAMPIRE. */
        public String onsetSubrace;
        public List<Long> exposureTimes = new ArrayList<>();
        public boolean hasLineage;
        public String lineageSire;
        public long lineageWhen;
        public boolean lineageCured;
        public boolean lineageAccidental;
        public boolean lineageRitual;
        public boolean lineageBestowed;
        // Morph state (1.4.17): the manifestation roll (once, ever), the
        // held unlock + which channel granted it, first-morph fact (the
        // omen repeats until then), and the personal church-beacon
        // toggle (null = the config default rules).
        public boolean morphRolled;
        public boolean morphUnlocked;
        public String morphSource;
        public boolean morphUsed;
        public Boolean morphBeacons;
        // Per-form unlock record (1.4.17 design change): form name ->
        // granting channel. THE one unlock state every channel writes.
        // The legacy morphUnlocked/morphSource pair above is the
        // pre-per-form shape; readPlayer migrates it into this map.
        public java.util.Map<String, String> morphForms = new java.util.LinkedHashMap<>();
        // The vampire turning roll is its own one-roll-ever flag.
        public boolean morphBatRolled;
        // The werewolf turning roll is its own one-roll-ever flag (1.4.23).
        public boolean morphWolfRolled;
        // Last form taken (the /morph default rule for non-vampires).
        public String morphLastForm;
        // Mentorship: when this teacher may teach again (epoch millis).
        public long morphTeachReadyAt;
        // NPC mentorship: an open petition's timestamp (0 = none).
        public long morphPetitionAt;
        // The Deep Drink: blood-debt horizon (epoch millis, 0 = none).
        public long morphDebtUntil;
        // Thematic feats: quiet counters, feat key -> progress.
        public java.util.Map<String, Long> morphFeats = new java.util.LinkedHashMap<>();
        // Armor stow (1.4.21): the four armor pieces a morph set aside
        // (ArmorStowLogic.Slot order — helmet, chestplate, leggings,
        // boots; nulls for pieces not worn). The stow is what lets a
        // morph survive relogs, restarts and death with its armor
        // intact: it is written BEFORE the slots clear and consumed
        // whole at restore.
        public List<ItemStack> morphStowedArmor = new ArrayList<>();

        /** True when the stow holds at least one piece. */
        public boolean hasStowedArmor() {
            return ArmorStowLogic.hasAny(morphStowedArmor);
        }

        /** True when the record carries no state at all (a player who never interacted). */
        public boolean isEmpty() {
            return race == null && !kit && subrace == null && !vampireHistory && !werewolfHistory
                    && vampireSince == 0 && werewolfSince == 0 && wardUntil == 0
                    && turningSire == null && !baseChoicePending
                    && onsetSire == null && (exposureTimes == null || exposureTimes.isEmpty())
                    && !hasLineage
                    && !morphRolled && !morphUnlocked && !morphUsed && morphBeacons == null
                    && morphForms.isEmpty() && !morphBatRolled && !morphWolfRolled && morphFeats.isEmpty()
                    && morphTeachReadyAt == 0 && morphPetitionAt == 0 && morphDebtUntil == 0
                    && !hasStowedArmor();
        }
    }

    /** One NPC citizen's persisted Door-3 state (onset + exposure history). */
    public static final class CitizenRecord {
        public String sire;
        public long started;
        /** The subrace a citizen onset grants on completion (1.4.23); null/absent = VAMPIRE. */
        public String onsetSubrace;
        public List<Long> exposureTimes = new ArrayList<>();
        // The citizen's RETAINED lineage sire (1.4.17): unlike the onset
        // sire above (which clears when the onset completes), this one
        // survives the turning, so a citizen's sire line stays readable
        // for the morph lineage check exactly as a player's does.
        public String lineageSire;
        // Citizen morph state (1.4.17): the same one-roll-ever
        // discipline as players — citizens are patient zeros too.
        public boolean morphRolled;
        public boolean morphUnlocked;
        public String morphSource;
        // NPC mentorship: when this citizen may initiate again.
        public long morphTeachReadyAt;

        public boolean isEmpty() {
            return sire == null && lineageSire == null
                    && (exposureTimes == null || exposureTimes.isEmpty())
                    && !morphRolled && !morphUnlocked;
        }
    }

    /** Outcome of the one-time legacy migration. */
    public record MigrationResult(boolean migrated, int players, int citizens, String backupName) {}

    private final File dataFolder;
    private final File playersDir;
    private final File citizensDir;
    private final File legacyFile;
    private final Logger logger;

    public RaceStore(File dataFolder, Logger logger) {
        this.dataFolder = dataFolder;
        this.playersDir = new File(dataFolder, "players");
        this.citizensDir = new File(dataFolder, "citizens");
        this.legacyFile = new File(dataFolder, "players.yml");
        this.logger = logger;
    }

    public File playersDir() { return playersDir; }
    public File citizensDir() { return citizensDir; }
    public File legacyFile() { return legacyFile; }
    public File playerFile(UUID uuid) { return new File(playersDir, uuid + ".yml"); }
    public File citizenFile(UUID cid) { return new File(citizensDir, cid + ".yml"); }

    // ------------------------------------------------------------ players

    /** Reads one player's record FRESH from disk; null when no file exists. Nothing is cached. */
    public PlayerRecord readPlayer(UUID uuid) {
        File file = playerFile(uuid);
        if (!file.exists()) return null;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        PlayerRecord rec = new PlayerRecord();
        rec.race = yaml.getString("race");
        rec.kit = yaml.getBoolean("kit", false);
        rec.subrace = yaml.getString("subrace");
        rec.vampireHistory = yaml.getBoolean("vampire-history", false);
        rec.werewolfHistory = yaml.getBoolean("werewolf-history", false);
        rec.vampireSince = yaml.getLong("vampire-since", 0L);
        rec.werewolfSince = yaml.getLong("werewolf-since", 0L);
        rec.wardUntil = yaml.getLong("ward-until", 0L);
        rec.turningSire = yaml.getString("turning-sire");
        rec.turningCompletes = yaml.getLong("turning-completes", 0L);
        rec.turningSubrace = yaml.getString("turning-subrace");
        rec.baseChoicePending = yaml.getBoolean("base-choice-pending", false);
        rec.onsetSire = yaml.getString("onset-sire");
        rec.onsetStarted = yaml.getLong("onset-started", 0L);
        rec.onsetSubrace = yaml.getString("onset-subrace");
        rec.exposureTimes = new ArrayList<>(yaml.getLongList("exposure-times"));
        if (yaml.contains("lineage-sire")) {
            rec.hasLineage = true;
            rec.lineageSire = yaml.getString("lineage-sire");
            rec.lineageWhen = yaml.getLong("lineage-when", 0L);
            rec.lineageCured = yaml.getBoolean("lineage-cured", false);
            rec.lineageAccidental = yaml.getBoolean("lineage-accidental", false);
            rec.lineageRitual = yaml.getBoolean("lineage-ritual", false);
            rec.lineageBestowed = yaml.getBoolean("lineage-bestowed", false);
        }
        rec.morphRolled = yaml.getBoolean("morph-rolled", false);
        rec.morphUnlocked = yaml.getBoolean("morph-unlocked", false);
        rec.morphSource = yaml.getString("morph-source");
        rec.morphUsed = yaml.getBoolean("morph-used", false);
        if (yaml.contains("morph-beacons")) rec.morphBeacons = yaml.getBoolean("morph-beacons", false);
        rec.morphBatRolled = yaml.getBoolean("morph-bat-rolled", false);
        rec.morphWolfRolled = yaml.getBoolean("morph-wolf-rolled", false);
        rec.morphLastForm = yaml.getString("morph-last-form");
        rec.morphTeachReadyAt = yaml.getLong("morph-teach-ready-at", 0L);
        rec.morphPetitionAt = yaml.getLong("morph-petition-at", 0L);
        rec.morphDebtUntil = yaml.getLong("morph-debt-until", 0L);
        org.bukkit.configuration.ConfigurationSection formsSec = yaml.getConfigurationSection("morph-forms");
        if (formsSec != null) {
            for (String key : formsSec.getKeys(false)) {
                String src = formsSec.getString(key);
                if (src != null) rec.morphForms.put(key, src);
            }
        }
        org.bukkit.configuration.ConfigurationSection featsSec = yaml.getConfigurationSection("morph-feats");
        if (featsSec != null) {
            for (String key : featsSec.getKeys(false)) {
                rec.morphFeats.put(key, featsSec.getLong(key, 0L));
            }
        }
        // Armor stow (1.4.21): one ItemStack per worn slot, keyed by
        // ArmorStowLogic.Slot name; absent keys read back as nulls.
        List<ItemStack> stow = new ArrayList<>();
        for (ArmorStowLogic.Slot slot : ArmorStowLogic.Slot.values()) {
            stow.add(yaml.getItemStack("morph-stowed-armor."
                    + slot.name().toLowerCase(java.util.Locale.ROOT)));
        }
        if (ArmorStowLogic.hasAny(stow)) rec.morphStowedArmor = stow;
        // Migration (per-form design change): a legacy single unlock
        // becomes a grant of the character's native form.
        if (rec.morphForms.isEmpty() && rec.morphUnlocked) {
            MorphForm nativeForm = MorphForm.forIdentity(Race.fromName(rec.race),
                    Subrace.fromName(rec.subrace) == Subrace.VAMPIRE);
            if (nativeForm != null) {
                rec.morphForms.put(nativeForm.name(), rec.morphSource == null ? "MANIFESTATION" : rec.morphSource);
            }
        }
        return rec;
    }

    /** Writes ONLY this player's file, from exactly this record (never a retained whole document). */
    public void writePlayer(UUID uuid, PlayerRecord rec) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (rec.race != null) yaml.set("race", rec.race);
        yaml.set("kit", rec.kit);
        if (rec.subrace != null) yaml.set("subrace", rec.subrace);
        if (rec.vampireHistory) yaml.set("vampire-history", true);
        if (rec.werewolfHistory) yaml.set("werewolf-history", true);
        if (rec.vampireSince > 0) yaml.set("vampire-since", rec.vampireSince);
        if (rec.werewolfSince > 0) yaml.set("werewolf-since", rec.werewolfSince);
        if (rec.wardUntil > 0) yaml.set("ward-until", rec.wardUntil);
        if (rec.turningSire != null) {
            yaml.set("turning-sire", rec.turningSire);
            yaml.set("turning-completes", rec.turningCompletes);
            if (rec.turningSubrace != null) yaml.set("turning-subrace", rec.turningSubrace);
        }
        if (rec.baseChoicePending) yaml.set("base-choice-pending", true);
        if (rec.onsetSire != null) {
            yaml.set("onset-sire", rec.onsetSire);
            yaml.set("onset-started", rec.onsetStarted);
            if (rec.onsetSubrace != null) yaml.set("onset-subrace", rec.onsetSubrace);
        }
        if (rec.exposureTimes != null && !rec.exposureTimes.isEmpty())
            yaml.set("exposure-times", new ArrayList<>(rec.exposureTimes));
        if (rec.hasLineage) {
            yaml.set("lineage-sire", rec.lineageSire);
            yaml.set("lineage-when", rec.lineageWhen);
            yaml.set("lineage-cured", rec.lineageCured);
            if (rec.lineageAccidental) yaml.set("lineage-accidental", true);
            if (rec.lineageRitual) yaml.set("lineage-ritual", true);
            if (rec.lineageBestowed) yaml.set("lineage-bestowed", true);
        }
        if (rec.morphRolled) yaml.set("morph-rolled", true);
        if (rec.morphUnlocked) yaml.set("morph-unlocked", true);
        if (rec.morphSource != null) yaml.set("morph-source", rec.morphSource);
        if (rec.morphUsed) yaml.set("morph-used", true);
        if (rec.morphBeacons != null) yaml.set("morph-beacons", rec.morphBeacons);
        if (rec.morphBatRolled) yaml.set("morph-bat-rolled", true);
        if (rec.morphWolfRolled) yaml.set("morph-wolf-rolled", true);
        if (rec.morphLastForm != null) yaml.set("morph-last-form", rec.morphLastForm);
        if (rec.morphTeachReadyAt > 0) yaml.set("morph-teach-ready-at", rec.morphTeachReadyAt);
        if (rec.morphPetitionAt > 0) yaml.set("morph-petition-at", rec.morphPetitionAt);
        if (rec.morphDebtUntil > 0) yaml.set("morph-debt-until", rec.morphDebtUntil);
        for (java.util.Map.Entry<String, String> e : rec.morphForms.entrySet()) {
            yaml.set("morph-forms." + e.getKey(), e.getValue());
        }
        for (java.util.Map.Entry<String, Long> e : rec.morphFeats.entrySet()) {
            if (e.getValue() != null && e.getValue() > 0) yaml.set("morph-feats." + e.getKey(), e.getValue());
        }
        if (rec.hasStowedArmor()) {
            List<ItemStack> stow = ArmorStowLogic.fixed(rec.morphStowedArmor);
            for (ArmorStowLogic.Slot slot : ArmorStowLogic.Slot.values()) {
                ItemStack piece = stow.get(slot.ordinal());
                if (piece != null) {
                    yaml.set("morph-stowed-armor." + slot.name().toLowerCase(java.util.Locale.ROOT), piece);
                }
            }
        }
        saveYaml(yaml, playerFile(uuid), playersDir);
    }

    /** UUIDs that have a per-player file on disk (directory scan; unparseable names skipped). */
    public List<UUID> playerIds() {
        return scanIds(playersDir);
    }

    // ------------------------------------------------------------ citizens

    /** Reads one citizen's record FRESH from disk; null when no file exists. */
    public CitizenRecord readCitizen(UUID cid) {
        File file = citizenFile(cid);
        if (!file.exists()) return null;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        CitizenRecord rec = new CitizenRecord();
        rec.sire = yaml.getString("sire");
        rec.started = yaml.getLong("started", 0L);
        rec.onsetSubrace = yaml.getString("onset-subrace");
        rec.exposureTimes = new ArrayList<>(yaml.getLongList("exposure-times"));
        rec.lineageSire = yaml.getString("lineage-sire");
        rec.morphRolled = yaml.getBoolean("morph-rolled", false);
        rec.morphUnlocked = yaml.getBoolean("morph-unlocked", false);
        rec.morphSource = yaml.getString("morph-source");
        rec.morphTeachReadyAt = yaml.getLong("morph-teach-ready-at", 0L);
        return rec;
    }

    /** Writes ONLY this citizen's file. */
    public void writeCitizen(UUID cid, CitizenRecord rec) {
        YamlConfiguration yaml = new YamlConfiguration();
        if (rec.sire != null) {
            yaml.set("sire", rec.sire);
            yaml.set("started", rec.started);
            if (rec.onsetSubrace != null) yaml.set("onset-subrace", rec.onsetSubrace);
        }
        if (rec.exposureTimes != null && !rec.exposureTimes.isEmpty())
            yaml.set("exposure-times", new ArrayList<>(rec.exposureTimes));
        if (rec.lineageSire != null) yaml.set("lineage-sire", rec.lineageSire);
        if (rec.morphRolled) yaml.set("morph-rolled", true);
        if (rec.morphUnlocked) yaml.set("morph-unlocked", true);
        if (rec.morphSource != null) yaml.set("morph-source", rec.morphSource);
        if (rec.morphTeachReadyAt > 0) yaml.set("morph-teach-ready-at", rec.morphTeachReadyAt);
        saveYaml(yaml, citizenFile(cid), citizensDir);
    }

    public List<UUID> citizenIds() {
        return scanIds(citizensDir);
    }

    // ------------------------------------------------------------ migration

    /**
     * One-time migration from the legacy shared players.yml: every
     * entry is written out as a per-player (or per-citizen) file, then
     * the legacy file is RETIRED to players.yml.bak-&lt;timestamp&gt; —
     * never deleted. Runs only while players.yml still exists, so it
     * is idempotent across boots (a crash mid-migration simply re-runs
     * it against the surviving legacy file).
     *
     * Merge rule (when a per-player file already exists — e.g. a
     * partial earlier migration): the record with the most PROGRESS
     * wins wholesale — progress scored by {@link #progressScore} (a
     * chosen race and a carried subrace dominate, then lineage,
     * vampirism age, kit, in-flight turning/onset, exposure depth);
     * ties break on the LATER latest timestamp; a full tie keeps the
     * existing per-player file (the newer store wins ties).
     */
    public MigrationResult migrateLegacy() {
        if (!legacyFile.exists()) return new MigrationResult(false, 0, 0, "");
        YamlConfiguration legacy = YamlConfiguration.loadConfiguration(legacyFile);
        Map<UUID, PlayerRecord> players = new HashMap<>();
        if (legacy.isConfigurationSection("players")) {
            for (String key : legacy.getConfigurationSection("players").getKeys(false)) {
                UUID uuid = parseUuid(key);
                if (uuid == null) continue;
                String base = "players." + key + ".";
                PlayerRecord rec = new PlayerRecord();
                rec.race = legacy.getString(base + "race");
                rec.kit = legacy.getBoolean(base + "kit", false);
                rec.subrace = legacy.getString(base + "subrace");
                rec.vampireHistory = legacy.getBoolean(base + "vampire-history", false);
                rec.vampireSince = legacy.getLong(base + "vampire-since", 0L);
                rec.wardUntil = legacy.getLong(base + "ward-until", 0L);
                rec.turningSire = legacy.getString(base + "turning-sire");
                rec.turningCompletes = legacy.getLong(base + "turning-completes", 0L);
                rec.baseChoicePending = legacy.getBoolean(base + "base-choice-pending", false);
                rec.onsetSire = legacy.getString(base + "onset-sire");
                rec.onsetStarted = legacy.getLong(base + "onset-started", 0L);
                rec.exposureTimes = new ArrayList<>(legacy.getLongList(base + "exposure-times"));
                players.put(uuid, rec);
            }
        }
        if (legacy.isConfigurationSection("lineage")) {
            for (String key : legacy.getConfigurationSection("lineage").getKeys(false)) {
                UUID progeny = parseUuid(key);
                if (progeny == null) continue;
                String base = "lineage." + key + ".";
                PlayerRecord rec = players.computeIfAbsent(progeny, k -> new PlayerRecord());
                rec.hasLineage = true;
                rec.lineageSire = legacy.getString(base + "sire");
                rec.lineageWhen = legacy.getLong(base + "when", 0L);
                rec.lineageCured = legacy.getBoolean(base + "cured", false);
                rec.lineageAccidental = legacy.getBoolean(base + "accidental", false);
                rec.lineageRitual = legacy.getBoolean(base + "ritual", false);
                rec.lineageBestowed = legacy.getBoolean(base + "bestowed", false);
            }
        }
        int playerCount = 0;
        for (Map.Entry<UUID, PlayerRecord> e : players.entrySet()) {
            PlayerRecord existing = readPlayer(e.getKey());
            writePlayer(e.getKey(), existing == null ? e.getValue() : mergePlayerRecords(existing, e.getValue()));
            playerCount++;
        }
        int citizenCount = 0;
        if (legacy.isConfigurationSection("citizen-onsets")) {
            for (String key : legacy.getConfigurationSection("citizen-onsets").getKeys(false)) {
                UUID cid = parseUuid(key);
                if (cid == null) continue;
                String base = "citizen-onsets." + key + ".";
                CitizenRecord rec = new CitizenRecord();
                rec.sire = legacy.getString(base + "sire");
                rec.started = legacy.getLong(base + "started", 0L);
                rec.exposureTimes = new ArrayList<>(legacy.getLongList(base + "exposure-times"));
                CitizenRecord existing = readCitizen(cid);
                writeCitizen(cid, existing == null ? rec : mergeCitizenRecords(existing, rec));
                citizenCount++;
            }
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        File backup = new File(dataFolder, "players.yml.bak-" + stamp);
        if (!legacyFile.renameTo(backup) && logger != null) {
            logger.warning("ArgutusRaces: could not retire players.yml to " + backup.getName()
                    + " — the legacy file stays in place and the migration will re-run next boot.");
            return new MigrationResult(true, playerCount, citizenCount, "");
        }
        return new MigrationResult(true, playerCount, citizenCount, backup.getName());
    }

    /** Progress score for the migration merge rule (see {@link #migrateLegacy}). */
    static int progressScore(PlayerRecord r) {
        int s = 0;
        if (r.race != null) s += 8;
        if (r.subrace != null) s += 8;
        if (r.hasLineage) s += 4;
        if (r.vampireSince > 0) s += 2;
        if (r.kit) s += 1;
        if (r.onsetSire != null) s += 1;
        if (r.turningSire != null) s += 1;
        if (r.exposureTimes != null) s += Math.min(r.exposureTimes.size(), 5);
        return s;
    }

    private static long latestStamp(PlayerRecord r) {
        return Math.max(Math.max(r.vampireSince, r.wardUntil),
                Math.max(r.turningCompletes, Math.max(r.onsetStarted, r.lineageWhen)));
    }

    /** The migration merge rule: most progress wins; later latest-stamp breaks ties; a full tie keeps the existing per-player record. */
    public static PlayerRecord mergePlayerRecords(PlayerRecord existing, PlayerRecord legacy) {
        int es = progressScore(existing), ls = progressScore(legacy);
        if (ls != es) return ls > es ? legacy : existing;
        return latestStamp(legacy) > latestStamp(existing) ? legacy : existing;
    }

    /** Citizen merge: an in-flight onset beats none; then exposure depth; then later onset start; a full tie keeps the existing file. */
    public static CitizenRecord mergeCitizenRecords(CitizenRecord existing, CitizenRecord legacy) {
        int es = (existing.sire != null ? 2 : 0) + Math.min(existing.exposureTimes.size(), 5);
        int ls = (legacy.sire != null ? 2 : 0) + Math.min(legacy.exposureTimes.size(), 5);
        if (ls != es) return ls > es ? legacy : existing;
        return legacy.started > existing.started ? legacy : existing;
    }

    // ------------------------------------------------------------ internals

    private void saveYaml(YamlConfiguration yaml, File file, File dir) {
        try {
            if (!dir.exists() && !dir.mkdirs()) {
                if (logger != null) logger.warning("ArgutusRaces: could not create " + dir + " to save " + file.getName());
                return;
            }
            yaml.save(file);
        } catch (IOException ex) {
            if (logger != null) logger.warning("ArgutusRaces: could not save " + file.getName() + ": " + ex.getMessage());
        }
    }

    private static List<UUID> scanIds(File dir) {
        List<UUID> out = new ArrayList<>();
        File[] files = dir.listFiles((d, name) -> name.endsWith(".yml"));
        if (files == null) return out;
        for (File f : files) {
            UUID uuid = parseUuid(f.getName().substring(0, f.getName().length() - 4));
            if (uuid != null) out.add(uuid);
        }
        return out;
    }

    private static UUID parseUuid(String raw) {
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
