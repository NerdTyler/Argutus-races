package com.argutus.races.hook;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Reflective read-only hook into ArgutusFaith (softdepend), used for citizen
 * turning disposition: a citizen's faith and that faith's tenets.
 * ArgutusFaith#faithOfNpc(UUID) is public API; tenets resolve through the
 * public chain ArgutusFaith#manager() -> FaithManager#religion(String) ->
 * Religion#tenets(). Any failure = hook unavailable, and disposition falls
 * back to the citizen record's own faith string with no tenet knowledge.
 */
public final class FaithHook {

    private final Logger logger;
    private boolean resolved;
    private Object faithPlugin;
    private Method faithOfNpcMethod;
    private Method managerMethod;
    private Method religionMethod;
    private Method tenetsMethod;

    public FaithHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (resolved) return faithPlugin != null;
        resolved = true;
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusFaith");
            if (plugin == null) {
                logger.info("ArgutusFaith not present - citizen disposition runs without faith knowledge.");
                return false;
            }
            faithOfNpcMethod = plugin.getClass().getMethod("faithOfNpc", UUID.class);
            try {
                managerMethod = plugin.getClass().getMethod("manager");
            } catch (NoSuchMethodException e) {
                managerMethod = null;
            }
            faithPlugin = plugin;
            return true;
        } catch (ReflectiveOperationException e) {
            logger.warning("ArgutusFaith hook failed (" + e.getMessage() + ") - disposition runs faith-blind.");
            faithPlugin = null;
            return false;
        }
    }

    public boolean available() {
        return resolve();
    }

    /** The citizen's faith id ("" when none/unknown). */
    public String faithOfNpc(UUID npcId) {
        if (!resolve()) return "";
        try {
            Object v = faithOfNpcMethod.invoke(faithPlugin, npcId);
            return v == null ? "" : String.valueOf(v);
        } catch (ReflectiveOperationException e) {
            return "";
        }
    }

    /** Tenets of a religion (empty when unresolvable). */
    public List<String> tenetsOf(String religionId) {
        if (!resolve() || religionId == null || religionId.isBlank() || managerMethod == null) {
            return List.of();
        }
        try {
            Object manager = managerMethod.invoke(faithPlugin);
            if (manager == null) return List.of();
            if (religionMethod == null) {
                religionMethod = manager.getClass().getMethod("religion", String.class);
            }
            Object religion = religionMethod.invoke(manager, religionId);
            if (religion == null) return List.of();
            if (tenetsMethod == null) {
                tenetsMethod = religion.getClass().getMethod("tenets");
            }
            Object tenets = tenetsMethod.invoke(religion);
            if (tenets instanceof List<?> list) {
                return list.stream().map(String::valueOf).toList();
            }
            return List.of();
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    /** Undeath/Death-tenet faiths welcome the turning (SPEC Door 2). */
    public boolean isDarkFaith(String religionId) {
        for (String t : tenetsOf(religionId)) {
            if ("UNDEATH".equalsIgnoreCase(t) || "DEATH".equalsIgnoreCase(t)) return true;
        }
        return false;
    }
}
