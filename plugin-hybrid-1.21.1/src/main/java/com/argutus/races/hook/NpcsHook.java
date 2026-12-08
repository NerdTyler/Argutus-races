package com.argutus.races.hook;

import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Reflective hook into ArgutusNpcs (softdepend) for CITIZEN TURNING
 * (SPEC Door 2). Citizens are identified by the "argutusnpcs:npc-id" PDC
 * tag ArgutusNpcs stamps on its entities; the citizen record itself is
 * reached through NpcManager#records() exactly as ArgutusFaith's hook
 * does. The subrace lives on the NPCs record (NpcRecord#subrace /
 * #setSubrace, added in NPCs 1.1.1); this hook never invents a second
 * citizen store. Any failure = hook unavailable, citizen turning off.
 *
 * RESOLUTION (1.4.6, audit HIGH-1): the NPCs 1.4.2 discipline via
 * {@link HookResolution}. TRANSIENT outcomes — ArgutusNpcs absent, not
 * yet enabled, manager() still NULL mid-enable (the old (d) null-seam:
 * the pre-1.4.6 resolve latched that null as a permanent failure), or
 * a records() invocation still throwing — are NEVER cached; every
 * citizen read/write retries resolution. Only a GENUINE signature
 * failure against an ENABLED NPCs (records()/record getters missing,
 * or the pre-1.1.1 record shape with no subrace field) hard-caches,
 * with a distinguishing PERMANENT log line. Resolution commits its
 * fields only on full success, so a half-probed state can never be
 * served. Because resolution is retried per call, a citizen onset
 * whose completion tick lands while this hook is briefly down is NOT
 * consumed — EffectsEngine completes it on a later tick once the
 * write lands (the HIGH-3 one-shot-consumption shape).
 */
public final class NpcsHook {

    public record CitizenInfo(UUID id, String name, String kind, String state, String race,
                              String subrace, String trait, String faith,
                              String ownerType, String ownerId) {
        public boolean alive() { return !"DEAD".equals(state) && !"QUIT".equals(state); }
        public boolean isCitizen() { return "CITIZEN".equalsIgnoreCase(kind); }
        public boolean alreadyVampire() { return "VAMPIRE".equalsIgnoreCase(subrace); }
        /** The werewolf sibling (1.4.23): the citizen subrace is a string on the NPCs record, read generically. */
        public boolean alreadyWerewolf() { return "WEREWOLF".equalsIgnoreCase(subrace); }
        /** Carries the named subrace (either curse), case-insensitive — the generic carrier read. */
        public boolean alreadyCarries(String subraceName) {
            return subraceName != null && subrace != null && subraceName.equalsIgnoreCase(subrace);
        }
    }

    private final Logger logger;
    private final HookResolution resolution = new HookResolution();
    private boolean absenceLogged;
    private Object manager;
    private Method recordsMethod, saveMethod;
    private Method rId, rKind, rState, rName, rRace, rTrait, rFaith, rOwnerType, rOwnerId;
    private Method rSubrace, rSetSubrace;
    private final NamespacedKey npcIdKey = NamespacedKey.fromString("argutusnpcs:npc-id");

    public NpcsHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (resolution.connected()) return true;
        if (resolution.hardFailed()) return false;
        Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusNpcs");
        if (plugin == null) {
            if (!absenceLogged) {
                absenceLogged = true;
                logger.info("ArgutusNpcs not present - citizen turning is OFF "
                        + "(retried on every call; a later-enabled NPCs connects).");
            }
            resolution.transientFailure();
            return false;
        }
        if (!plugin.isEnabled()) {
            resolution.transientFailure(); // still enabling — retry next call
            return false;
        }
        // Resolve into LOCALS; commit to fields only on full success.
        Object mgr;
        try {
            try {
                mgr = plugin.getClass().getMethod("manager").invoke(plugin);
            } catch (NoSuchMethodException e) {
                Field f = plugin.getClass().getDeclaredField("manager");
                f.setAccessible(true);
                mgr = f.get(plugin);
            }
        } catch (NoSuchFieldException e) {
            return hardFail("enabled ArgutusNpcs exposes no manager() method or manager field");
        } catch (ReflectiveOperationException | RuntimeException e) {
            resolution.transientFailure(); // manager() still throwing mid-enable — retry
            return false;
        }
        if (mgr == null) {
            // The null-seam: NPCs enabled but its manager is not built
            // yet. TRANSIENT — never latched (the pre-1.4.6 bug).
            resolution.transientFailure();
            return false;
        }
        try {
            Method records = mgr.getClass().getMethod("records");
            Method save;
            try { save = mgr.getClass().getMethod("save"); } catch (NoSuchMethodException e) { save = null; }
            Object probe;
            try {
                probe = records.invoke(mgr);
            } catch (ReflectiveOperationException e) {
                resolution.transientFailure(); // records() not readable yet — retry
                return false;
            }
            if (!(probe instanceof Collection<?> col)) {
                return hardFail("NpcManager#records() did not return a Collection");
            }
            Class<?> recClass = null;
            for (Object o : col) { if (o != null) { recClass = o.getClass(); break; } }
            if (recClass == null) {
                try {
                    recClass = Class.forName("com.argutus.npcs.model.NpcRecord");
                } catch (ClassNotFoundException e) {
                    return hardFail("citizen record class com.argutus.npcs.model.NpcRecord not found");
                }
            }
            Method id = recClass.getMethod("id");
            Method kind = recClass.getMethod("kind");
            Method name = recClass.getMethod("name");
            Method race = recClass.getMethod("race");
            Method trait = recClass.getMethod("trait");
            Method ownerType = recClass.getMethod("ownerType");
            Method ownerId = recClass.getMethod("ownerId");
            Method state;
            try { state = recClass.getMethod("state"); } catch (NoSuchMethodException e) { state = null; }
            Method faith;
            try { faith = recClass.getMethod("faith"); } catch (NoSuchMethodException e) { faith = null; }
            Method subrace, setSubrace;
            try {
                subrace = recClass.getMethod("subrace");
                setSubrace = recClass.getMethod("setSubrace", String.class);
            } catch (NoSuchMethodException e) {
                // NPCs older than 1.1.1: no subrace field shape — a
                // genuine signature fact about an enabled plugin.
                logger.warning("ArgutusNpcs has no citizen subrace field (needs 1.1.1+) - citizen turning is OFF.");
                return hardFail("citizen record has no subrace/setSubrace (pre-1.1.1 shape)");
            }
            this.manager = mgr;
            this.recordsMethod = records;
            this.saveMethod = save;
            this.rId = id; this.rKind = kind; this.rName = name; this.rRace = race;
            this.rTrait = trait; this.rOwnerType = ownerType; this.rOwnerId = ownerId;
            this.rState = state; this.rFaith = faith;
            this.rSubrace = subrace; this.rSetSubrace = setSubrace;
            resolution.success();
            logger.info("ArgutusNpcs hooked - citizen turning live.");
            return true;
        } catch (NoSuchMethodException e) {
            return hardFail("enabled ArgutusNpcs is missing a required method (" + e.getMessage() + ")");
        }
    }

    /** Latch a genuine post-enable signature failure, with its distinguishing line. */
    private boolean hardFail(String why) {
        resolution.genuineFailure();
        logger.warning("ArgutusNpcs hook PERMANENTLY failed: " + why + " - citizen turning is OFF this session.");
        return false;
    }

    public boolean available() {
        return resolve();
    }

    /** The citizen record id stamped on an entity, or null when not a citizen entity. */
    public UUID citizenIdOf(Entity entity) {
        if (entity == null || npcIdKey == null) return null;
        String raw = entity.getPersistentDataContainer().get(npcIdKey, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Object recordOf(UUID citizenId) {
        if (!resolve()) return null;
        try {
            Object all = recordsMethod.invoke(manager);
            if (!(all instanceof Collection<?> col)) return null;
            for (Object rec : col) {
                if (rec != null && citizenId.equals(rId.invoke(rec))) return rec;
            }
            return null;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private String str(Method m, Object rec, String fallback) {
        if (m == null) return fallback;
        try {
            Object v = m.invoke(rec);
            return v == null ? fallback : String.valueOf(v);
        } catch (ReflectiveOperationException e) {
            return fallback;
        }
    }

    public CitizenInfo citizen(UUID citizenId) {
        Object rec = recordOf(citizenId);
        if (rec == null) return null;
        return new CitizenInfo(citizenId,
                str(rName, rec, "Citizen"), str(rKind, rec, ""), str(rState, rec, "ACTIVE"),
                str(rRace, rec, "HUMAN"), str(rSubrace, rec, ""), str(rTrait, rec, "NONE"),
                str(rFaith, rec, ""), str(rOwnerType, rec, ""), str(rOwnerId, rec, ""));
    }

    /** Writes the subrace onto the citizen record and persists the NPCs store. */
    public boolean setCitizenSubrace(UUID citizenId, String subrace) {
        Object rec = recordOf(citizenId);
        if (rec == null) return false;
        try {
            rSetSubrace.invoke(rec, subrace == null ? "" : subrace);
            if (saveMethod != null) saveMethod.invoke(manager);
            return true;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
