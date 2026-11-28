package com.argutus.races.hook;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.logging.Logger;

/**
 * Reflective write-only hook into the ArgutusCore Annals (softdepend):
 * ArgutusCore#annals(String type, String text), the same one-method surface
 * ArgutusNpcs uses. Notable turnings and cures are chronicle material;
 * every failure is silent — the chronicle is an enhancement, never a
 * dependency.
 */
public final class AnnalsHook {

    private final Logger logger;
    private boolean resolved;
    private Object core;
    private Method annalsMethod;

    public AnnalsHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (resolved) return core != null;
        resolved = true;
        try {
            Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusCore");
            if (plugin == null) return false;
            annalsMethod = plugin.getClass().getMethod("annals", String.class, String.class);
            core = plugin;
            return true;
        } catch (ReflectiveOperationException e) {
            logger.fine("Annals hook unavailable (" + e.getMessage() + ") - turnings will not be chronicled.");
            core = null;
            return false;
        }
    }

    public void record(String type, String text) {
        if (!resolve()) return;
        try {
            annalsMethod.invoke(core, type, text);
        } catch (ReflectiveOperationException ignored) {
        }
    }
}
