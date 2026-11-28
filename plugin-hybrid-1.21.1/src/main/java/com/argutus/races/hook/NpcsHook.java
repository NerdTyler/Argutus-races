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
 */
public final class NpcsHook {

    public record CitizenInfo(UUID id, String name, String kind, String state, String race,
                              String subrace, String trait, String faith,
                              String ownerType, String ownerId) {
        public boolean alive() { return !"DEAD".equals(state) && !"QUIT".equals(state); }
        public boolean isCitizen() { return "CITIZEN".equalsIgnoreCase(kind); }
        public boolean alreadyVampire() { return "VAMPIRE".equalsIgnoreCase(subrace); }
    }

    private final Logger logger;
    private boolean resolved, ok;
    private Object manager;
    private Method recordsMethod, saveMethod;
    private Method rId, rKind, rState, rName, rRace, rTrait, rFaith, rOwnerType, rOwnerId;
    private Method rSubrace, rSetSubrace;
    private final NamespacedKey npcIdKey = NamespacedKey.fromString("argutusnpcs:npc-id");

    public NpcsHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (resolved) return ok;
        resolved = true;
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusNpcs");
            if (plugin == null) {
                logger.info("ArgutusNpcs not present - citizen turning is OFF.");
                return false;
            }
            try {
                manager = plugin.getClass().getMethod("manager").invoke(plugin);
            } catch (NoSuchMethodException e) {
                Field f = plugin.getClass().getDeclaredField("manager");
                f.setAccessible(true);
                manager = f.get(plugin);
            }
            if (manager == null) return false;
            recordsMethod = manager.getClass().getMethod("records");
            try { saveMethod = manager.getClass().getMethod("save"); } catch (NoSuchMethodException e) { saveMethod = null; }
            Object probe = recordsMethod.invoke(manager);
            if (!(probe instanceof Collection<?> col)) return false;
            Class<?> recClass = null;
            for (Object o : col) { if (o != null) { recClass = o.getClass(); break; } }
            if (recClass == null) recClass = Class.forName("com.argutus.npcs.model.NpcRecord");
            rId = recClass.getMethod("id");
            rKind = recClass.getMethod("kind");
            rName = recClass.getMethod("name");
            rRace = recClass.getMethod("race");
            rTrait = recClass.getMethod("trait");
            rOwnerType = recClass.getMethod("ownerType");
            rOwnerId = recClass.getMethod("ownerId");
            try { rState = recClass.getMethod("state"); } catch (NoSuchMethodException e) { rState = null; }
            try { rFaith = recClass.getMethod("faith"); } catch (NoSuchMethodException e) { rFaith = null; }
            try {
                rSubrace = recClass.getMethod("subrace");
                rSetSubrace = recClass.getMethod("setSubrace", String.class);
            } catch (NoSuchMethodException e) {
                // NPCs older than 1.1.1: no subrace field shape — turning stays off.
                rSubrace = null;
                rSetSubrace = null;
                logger.warning("ArgutusNpcs has no citizen subrace field (needs 1.1.1+) - citizen turning is OFF.");
                return false;
            }
            ok = true;
            logger.info("ArgutusNpcs hooked - citizen turning live.");
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            logger.warning("ArgutusNpcs hook failed (" + e.getMessage() + ") - citizen turning is OFF.");
            ok = false;
            return false;
        }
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
