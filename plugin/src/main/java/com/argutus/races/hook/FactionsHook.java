package com.argutus.races.hook;

import com.argutus.races.FactionLogic;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.logging.Logger;

/**
 * Reflective read-only hook into ArgutusFactions, used by the thrall
 * friendly-fire guard: a vampire's summoned thrall must never attack a
 * member of the vampire's faction. Resolved chain (verified against
 * ArgutusFactions 1.6.x source):
 *   ArgutusFactions#manager() -> FactionManager#factionOf(UUID) -> Faction#id()
 *
 * Deliberately NOT declared in plugin.yml's softdepend: ArgutusFactions
 * already softdepends ArgutusRaces, and a mutual softdepend is a circular
 * ordering trap — the hook is fully reflective and lazy, so it needs no
 * declaration.
 *
 * RESOLUTION IS LAZY AND SUCCESS-ONLY. A Factions plugin that is absent,
 * not yet enabled, or whose manager() is still null is a TRANSIENT state
 * and is retried on the next call — never cached as a failure. (The
 * ArgutusNPCs 1.3.2 hook cached exactly that transient failure and its
 * faction layer stayed dead for whole sessions; this class does not
 * repeat the mistake.) When the hook is unavailable, every caller falls
 * back to the pre-1.4.3 owner-only thrall protection, and Races works
 * unchanged with Factions absent.
 *
 * Faction membership is read LIVE on every query — never cached — so a
 * 30-second thrall honours a faction change that happens mid-summon.
 */
public final class FactionsHook {

    private final Logger logger;
    private Plugin factionsPlugin;
    private Method managerMethod;
    private Method factionOfMethod;
    private Method factionIdMethod;
    // Leader sub-seam (1.4.17, the morph founder gate): manager.byId ->
    // Faction.leader. Probed separately so its absence never disturbs
    // the thrall guard's resolution above.
    private Method byIdMethod;
    private Method factionLeaderMethod;
    private boolean leaderSeamProbed;
    // Homeland sub-seam (1.4.23): Faction#compositionStatus /
    // #compositionRace + FactionManager#claimOwnerAt(Location).
    // Probed separately, same discipline as the leader sub-seam.
    private Method compositionStatusMethod;
    private Method compositionRaceMethod;
    private Method claimOwnerAtMethod;
    private boolean homelandSeamProbed;
    private boolean failureLogged;

    public FactionsHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (factionsPlugin != null) return true;
        Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusFactions");
        if (plugin == null || !plugin.isEnabled()) return false; // transient — retry on a later call
        try {
            Method manager = plugin.getClass().getMethod("manager");
            Object mgr = manager.invoke(plugin);
            if (mgr == null) return false; // Factions still starting — retry on a later call
            Method factionOf = mgr.getClass().getMethod("factionOf", UUID.class);
            Method id = factionOf.getReturnType().getMethod("id");
            this.managerMethod = manager;
            this.factionOfMethod = factionOf;
            this.factionIdMethod = id;
            this.factionsPlugin = plugin;
            logger.info("ArgutusFactions hooked - thralls will not attack their owner's faction members.");
            return true;
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!failureLogged) {
                failureLogged = true;
                logger.warning("ArgutusFactions hook could not resolve (" + e.getMessage()
                        + ") - thrall faction guard runs owner-only until it resolves; resolution keeps retrying.");
            }
            return false;
        }
    }

    public boolean available() {
        return resolve();
    }

    /** The player's live faction id, or null when factionless / hook unavailable. Read fresh on every call. */
    public UUID factionIdOf(UUID player) {
        if (player == null || !resolve()) return null;
        try {
            Object manager = managerMethod.invoke(factionsPlugin);
            if (manager == null) return null;
            Object faction = factionOfMethod.invoke(manager, player);
            if (faction == null) return null;
            Object id = factionIdMethod.invoke(faction);
            return id instanceof UUID uuid ? uuid : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** Live same-faction test between two players, evaluated at call time. */
    public boolean sameFaction(UUID a, UUID b) {
        if (a == null || b == null) return false;
        return FactionLogic.sameFaction(factionIdOf(a), factionIdOf(b));
    }

    /**
     * The faction-honor leadership read (1.4.17): is LEADER the current
     * leader of MEMBER's faction? Chain: manager().factionOf(member)
     * -> Faction#leader(). False on any unreadable step (an honor is
     * never bestowed on an unverifiable claim).
     */
    public boolean isFactionLeader(UUID leader, UUID member) {
        if (leader == null || member == null || !resolve()) return false;
        if (!leaderSeamProbed) {
            leaderSeamProbed = true;
            try {
                Object mgr = managerMethod.invoke(factionsPlugin);
                if (mgr != null) {
                    byIdMethod = mgr.getClass().getMethod("byId", UUID.class);
                    factionLeaderMethod = byIdMethod.getReturnType().getMethod("leader");
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                byIdMethod = null;
                factionLeaderMethod = null;
            }
        }
        if (factionLeaderMethod == null) return false;
        try {
            Object manager = managerMethod.invoke(factionsPlugin);
            if (manager == null) return false;
            Object faction = factionOfMethod.invoke(manager, member);
            if (faction == null) return false;
            Object actual = factionLeaderMethod.invoke(faction);
            return leader.equals(actual);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }

    /**
     * A faction's leader id (1.4.17): the morph founder gate's
     * NPC-led test reads it — a faction is NPC-led when its leader is
     * an NPC citizen (the caller checks the leader against the NPCs
     * records). Chain: ArgutusFactions#manager() ->
     * FactionManager#byId(UUID) -> Faction#leader(). Null when the
     * hook, the faction, or the leader cannot be read — the gate
     * fails closed on null.
     */
    public UUID factionLeaderOf(UUID factionId) {
        if (factionId == null || !resolve()) return null;
        if (!leaderSeamProbed) {
            leaderSeamProbed = true;
            try {
                Object mgr = managerMethod.invoke(factionsPlugin);
                if (mgr != null) {
                    byIdMethod = mgr.getClass().getMethod("byId", UUID.class);
                    factionLeaderMethod = byIdMethod.getReturnType().getMethod("leader");
                }
            } catch (ReflectiveOperationException | RuntimeException e) {
                byIdMethod = null;
                factionLeaderMethod = null;
            }
        }
        if (byIdMethod == null || factionLeaderMethod == null) return null;
        try {
            Object manager = managerMethod.invoke(factionsPlugin);
            if (manager == null) return null;
            Object faction = byIdMethod.invoke(manager, factionId);
            if (faction == null) return null;
            Object leader = factionLeaderMethod.invoke(faction);
            return leader instanceof UUID uuid ? uuid : null;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** One homeland read: the player's faction composition + whether they stand in that faction's own claimed land. */
    public record HomelandInfo(String compositionStatus, String compositionRace, boolean inOwnLand) {}

    private void probeHomelandSeam(Object manager) {
        if (homelandSeamProbed) return;
        homelandSeamProbed = true;
        try {
            Object faction = factionOfMethod.invoke(manager,
                    UUID.fromString("00000000-0000-0000-0000-000000000000"));
            Class<?> factionClass;
            if (faction != null) {
                factionClass = faction.getClass();
            } else {
                // No faction for the probe uuid (the normal case): the
                // Faction class is resolved by name, the pilgrim-probe
                // pattern — a missing class leaves the seam dark.
                factionClass = Class.forName("com.argutus.factions.model.Faction");
            }
            compositionStatusMethod = factionClass.getMethod("compositionStatus");
            compositionRaceMethod = factionClass.getMethod("compositionRace");
            claimOwnerAtMethod = manager.getClass().getMethod("claimOwnerAt",
                    org.bukkit.Location.class);
        } catch (ReflectiveOperationException | RuntimeException e) {
            compositionStatusMethod = null;
            compositionRaceMethod = null;
            claimOwnerAtMethod = null;
        }
    }

    /**
     * THE HOMELAND READ (1.4.23): the player's own faction's composition
     * (status + state race) and whether the player's location stands in
     * that faction's claimed land (FactionManager#claimOwnerAt). Null
     * when the hook, the faction, or the seam cannot answer — callers
     * read null as NO homeland relief (fail to the full penalty).
     * Factions supplies identity + territory only; the passive itself
     * is applied inside Races (the vampire sunlight precedent).
     */
    public HomelandInfo homelandOf(UUID player, org.bukkit.Location location) {
        if (player == null || location == null || !resolve()) return null;
        try {
            Object manager = managerMethod.invoke(factionsPlugin);
            if (manager == null) return null;
            probeHomelandSeam(manager);
            if (compositionStatusMethod == null || claimOwnerAtMethod == null) return null;
            Object faction = factionOfMethod.invoke(manager, player);
            if (faction == null) return null;
            Object myId = factionIdMethod.invoke(faction);
            Object status = compositionStatusMethod.invoke(faction);
            Object stateRace = compositionRaceMethod.invoke(faction);
            Object owner = claimOwnerAtMethod.invoke(manager, location);
            boolean inOwn = false;
            if (owner != null && myId instanceof UUID mine) {
                Object ownerId = factionIdMethod.invoke(owner);
                inOwn = mine.equals(ownerId);
            }
            return new HomelandInfo(status == null ? null : String.valueOf(status),
                    stateRace == null ? null : String.valueOf(stateRace), inOwn);
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }
}
