package com.argutus.races;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Per-church morph traits + beacons (1.4.17): one small file,
 * {@code morph-churches.yml} in the SHARED {@code players/} directory
 * (1.4.20 — the file originally sat in the data-folder ROOT, which is
 * NOT shared: vanilla bind-mounts only hybrid's ArgutusRaces/players
 * directory, so a root file would have diverged the first time either
 * server wrote it; the store's design always promised the shared
 * directory and now the path keeps the promise), so both servers read
 * the same churches, exactly as with the per-player files. A "church"
 * here is an ArgutusFaith religion (churches are Faith's; Races only
 * records what a church TEACHES).
 *
 * Each entry: the designated morph TRAIT (the form the church's rite
 * bestows — set by the founder, from a form the founder holds), the
 * designating founder, and the founder-lit BEACON flag. An entry may
 * carry a beacon with no trait yet (a beacon marks the church itself;
 * finding churches is meant to be easy).
 *
 * Reads are FRESH from disk on every call (the file is tiny and the
 * calls are rite/designation-time, plus a throttled beacon snapshot);
 * writes rewrite the whole file under synchronization — designations
 * and beacon flips are rare, deliberate acts, so no merge machinery
 * is warranted. Discovery rule: nothing in this store is ever listed
 * to players — the rite reads only the church the seeker stands at.
 */
public class MorphChurchStore {

    /** One church's morph record. Trait may be null (beacon lit, nothing taught yet). */
    public record ChurchEntry(String religionId, MorphForm trait, UUID founder,
                              boolean beacon, long designatedAt) {}

    private final File file;
    private final Logger logger;

    /**
     * The store's file: {@code players/morph-churches.yml} under the
     * data folder — inside the one directory both servers share (see
     * the class header). Static and pure so the resolution itself is
     * unit-tested: the store must never drift back to the root.
     */
    public static File storeFile(File dataFolder) {
        return new File(new File(dataFolder, "players"), "morph-churches.yml");
    }

    public MorphChurchStore(File dataFolder, Logger logger) {
        this.file = storeFile(dataFolder);
        this.logger = logger;
    }

    public File file() { return file; }

    /** Every church entry on disk, fresh. Empty when the file does not exist yet. */
    public synchronized Map<String, ChurchEntry> readAll() {
        Map<String, ChurchEntry> out = new LinkedHashMap<>();
        if (!file.exists()) return out;
        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        if (!yaml.isConfigurationSection("churches")) return out;
        for (String religionId : yaml.getConfigurationSection("churches").getKeys(false)) {
            String base = "churches." + religionId + ".";
            UUID founder = null;
            String founderRaw = yaml.getString(base + "founder");
            if (founderRaw != null) {
                try { founder = UUID.fromString(founderRaw); } catch (IllegalArgumentException ignored) {}
            }
            out.put(religionId, new ChurchEntry(religionId,
                    MorphForm.fromName(yaml.getString(base + "trait")),
                    founder,
                    yaml.getBoolean(base + "beacon", false),
                    yaml.getLong(base + "designated-at", 0L)));
        }
        return out;
    }

    /** One church's entry, fresh from disk; null when the church carries no morph record. */
    public ChurchEntry entry(String religionId) {
        if (religionId == null) return null;
        return readAll().get(religionId);
    }

    /** The form a church's rite bestows, or null when it teaches nothing. */
    public MorphForm traitOf(String religionId) {
        ChurchEntry e = entry(religionId);
        return e == null ? null : e.trait();
    }

    /** Whether the church's founder has lit its beacon. */
    public boolean beaconOn(String religionId) {
        ChurchEntry e = entry(religionId);
        return e != null && e.beacon();
    }

    /** The founder designates (or re-designates) the church's trait; the beacon flag is preserved. */
    public synchronized void designate(String religionId, MorphForm trait, UUID founder) {
        Map<String, ChurchEntry> all = readAll();
        ChurchEntry old = all.get(religionId);
        all.put(religionId, new ChurchEntry(religionId, trait, founder,
                old != null && old.beacon(), System.currentTimeMillis()));
        writeAll(all);
    }

    /** The founder lights or douses the church's beacon (creates a trait-less entry if needed). */
    public synchronized void setBeacon(String religionId, UUID founder, boolean on) {
        Map<String, ChurchEntry> all = readAll();
        ChurchEntry old = all.get(religionId);
        all.put(religionId, new ChurchEntry(religionId,
                old == null ? null : old.trait(),
                old != null && old.founder() != null ? old.founder() : founder,
                on,
                old == null ? 0L : old.designatedAt()));
        writeAll(all);
    }

    private void writeAll(Map<String, ChurchEntry> all) {
        YamlConfiguration yaml = new YamlConfiguration();
        for (ChurchEntry e : all.values()) {
            String base = "churches." + e.religionId() + ".";
            if (e.trait() != null) yaml.set(base + "trait", e.trait().name());
            if (e.founder() != null) yaml.set(base + "founder", e.founder().toString());
            yaml.set(base + "beacon", e.beacon());
            if (e.designatedAt() > 0) yaml.set(base + "designated-at", e.designatedAt());
        }
        try {
            File parent = file.getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                if (logger != null) logger.warning("ArgutusRaces: could not create " + parent + " for morph-churches.yml");
                return;
            }
            yaml.save(file);
        } catch (IOException ex) {
            if (logger != null) logger.warning("ArgutusRaces: could not save morph-churches.yml: " + ex.getMessage());
        }
    }
}
