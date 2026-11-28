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
    private Method isBlessedMethod;
    private Method blessingExpiryMethod;
    private boolean blessingSeamProbed;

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

    // --------------------------------------------------- blessing seam

    /**
     * THE BLESSING SEAM (Door 3 defense, Tyler 2026-11-27 21:14). The
     * blessing STATE is owned by ArgutusFaith — the rite is Faith's
     * (priest desk / faith-role player, cure-rite rails, offering priced
     * as maintenance: Races config subrace.blessing-offering /
     * subrace.blessing-days are the cited DESIGN DEFAULTS). Races only
     * READS it, reflectively, exactly like faithOfNpc above.
     * CONTRACT for the Faith pass: ArgutusFaith must expose
     *   public boolean isBlessed(UUID subject)
     * and optionally
     *   public long blessingExpiryMillis(UUID subject)
     * on the plugin class. Until that lands, the seam reads NOT blessed
     * (fail-open is stated, never hidden: the gate simply has nothing to
     * read yet) and isBlessed logs the missing seam once.
     */
    private void probeBlessingSeam() {
        if (blessingSeamProbed || !resolve()) return;
        blessingSeamProbed = true;
        try { isBlessedMethod = faithPlugin.getClass().getMethod("isBlessed", UUID.class); }
        catch (NoSuchMethodException e) { isBlessedMethod = null; }
        try { blessingExpiryMethod = faithPlugin.getClass().getMethod("blessingExpiryMillis", UUID.class); }
        catch (NoSuchMethodException e) { blessingExpiryMethod = null; }
        if (isBlessedMethod == null) {
            logger.warning("ArgutusFaith blessing seam NOT FOUND (no isBlessed(UUID) on ArgutusFaith) - "
                    + "Door 3 blessing gate reads unblessed until the Faith pass ships it.");
        }
    }

    /** True only while the subject holds a LIVE Faith blessing. Chance-0 gate for Door 3. */
    public boolean isBlessed(UUID subject) {
        if (subject == null || !resolve()) return false;
        probeBlessingSeam();
        if (isBlessedMethod == null) return false;
        try {
            Object v = isBlessedMethod.invoke(faithPlugin, subject);
            return Boolean.TRUE.equals(v);
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }

    /** Blessing expiry millis from Faith, or 0 when unknown / seam absent. */
    public long blessingExpiryMillis(UUID subject) {
        if (subject == null || !resolve()) return 0L;
        probeBlessingSeam();
        if (blessingExpiryMethod == null) return 0L;
        try {
            Object v = blessingExpiryMethod.invoke(faithPlugin, subject);
            return v instanceof Number n ? n.longValue() : 0L;
        } catch (ReflectiveOperationException e) {
            return 0L;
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
