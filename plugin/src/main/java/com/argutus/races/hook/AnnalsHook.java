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
 *
 * RESOLUTION (1.4.6, audit HIGH-1): the NPCs 1.4.2 discipline via
 * {@link HookResolution} — a transient outcome (Core absent or not yet
 * enabled) is NEVER cached and retries on the next record() call; only
 * a genuine signature failure against an ENABLED Core (no annals
 * method on that build) hard-caches, with a distinguishing log line.
 * The pre-1.4.6 hook latched the first outcome for the life of the JVM.
 */
public final class AnnalsHook {

    private final Logger logger;
    private final HookResolution resolution = new HookResolution();
    private Object core;
    private Method annalsMethod;

    public AnnalsHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (resolution.connected()) return true;
        if (resolution.hardFailed()) return false;
        Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusCore");
        if (plugin == null || !plugin.isEnabled()) {
            resolution.transientFailure(); // absent / still enabling — retry next call
            return false;
        }
        try {
            Method m = plugin.getClass().getMethod("annals", String.class, String.class);
            this.annalsMethod = m;
            this.core = plugin;
            resolution.success();
            return true;
        } catch (NoSuchMethodException e) {
            // ENABLED target without the method: a genuine signature
            // failure — hard-cache it (distinguishing PERMANENT line).
            resolution.genuineFailure();
            logger.warning("Annals hook PERMANENTLY unavailable: enabled ArgutusCore has no "
                    + "annals(String, String) method (" + e.getMessage()
                    + ") - turnings will not be chronicled this session.");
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
