package com.argutus.races.hook;

import com.argutus.races.SubraceLogic;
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
 *
 * RESOLUTION (1.4.6, audit HIGH-1): the NPCs 1.4.2 discipline via
 * {@link HookResolution}, for the base seam AND both sub-seams (blessing,
 * relapse). TRANSIENT outcomes — Faith absent, present but not yet
 * enabled, manager() still null mid-enable — are NEVER cached; the next
 * call retries. Only a GENUINE signature failure against an ENABLED
 * Faith (a method the contract requires does not exist on that build)
 * hard-caches, with a distinguishing PERMANENT log line. The pre-1.4.6
 * hook latched the first outcome of every seam for the life of the JVM,
 * and the enable-path available() call poisoned it deterministically
 * on any boot where Faith was mid-enable.
 *
 * BLESSING FAILURE DIRECTION (1.4.6): the blessing seam now FAILS
 * CLOSED for the turning gates. {@link #blessingStatusOf} distinguishes
 * a KNOWN unblessed subject from an UNREADABLE one (UNKNOWN); the
 * turning gates use {@link #blessingBlocksTurning}, which blocks on
 * UNKNOWN exactly as on BLESSED. A genuinely ABSENT Faith is not
 * UNKNOWN: with no Faith installed no blessing can exist, so the
 * status is UNBLESSED and Races runs unchanged. (No config setting
 * governs this direction — it was a code-level fail-open before 1.4.6,
 * stated in this class's own javadoc; 1.4.6 reverses it for the gates.
 * The display read {@link #isBlessed} keeps its exact contract: true
 * only for a KNOWN live blessing.)
 */
public final class FaithHook {

    /**
     * A FULL-RELAPSE cure state (1.4.23, Faith 1.2.18 contract): Faith's
     * cureStateOf returns "VAMPIRE_AGAIN" for a vampire relapse and
     * "WEREWOLF_AGAIN" for a werewolf relapse — both read as stage 4
     * (full relapse) on this side. Pure and static for unit tests.
     */
    public static boolean isFullRelapseState(String cureState) {
        return "VAMPIRE_AGAIN".equals(cureState) || "WEREWOLF_AGAIN".equals(cureState);
    }

    /** Which curse a full-relapse cure state names ("VAMPIRE"/"WEREWOLF"), or null. */
    public static String fullRelapseSubrace(String cureState) {
        if ("VAMPIRE_AGAIN".equals(cureState)) return "VAMPIRE";
        if ("WEREWOLF_AGAIN".equals(cureState)) return "WEREWOLF";
        return null;
    }

    /** Tri-state blessing read: the seam either answers, or it cannot. */
    public enum BlessingStatus { BLESSED, UNBLESSED, UNKNOWN }

    /**
     * The turning-gate decision over a blessing read, pure for tests:
     * a gate may proceed only on a KNOWN unblessed subject. UNKNOWN
     * blocks exactly as BLESSED does (fail-closed).
     */
    public static boolean blocksTurning(BlessingStatus status) {
        return status != BlessingStatus.UNBLESSED;
    }

    private final Logger logger;
    private final HookResolution resolution = new HookResolution();
    private boolean absenceLogged;
    private Object faithPlugin;
    private Method faithOfNpcMethod;
    private Method managerMethod;
    private Method religionMethod;
    private Method tenetsMethod;
    // Blessing sub-seam probe states: 0 = unprobed, 1 = present, 2 = genuinely absent (hard).
    private Method isBlessedMethod;
    private Method blessingExpiryMethod;
    private int blessingSeamState;
    // Relapse sub-seam: each part latches only when its probe COMPLETES
    // (method found, or genuinely absent on an enabled Faith with a
    // reachable manager). A null manager leaves the part unprobed.
    private Method cureStateMethod;
    private boolean cureStateSeamDone;
    private Method pilgrimStateMethod;
    private Method stateRelapseStageMethod;
    private boolean pilgrimSeamDone;
    private boolean relapseAbsenceWarned;

    public FaithHook(Logger logger) {
        this.logger = logger;
    }

    private boolean resolve() {
        if (resolution.connected()) return true;
        if (resolution.hardFailed()) return false;
        Plugin plugin = Bukkit.getPluginManager().getPlugin("ArgutusFaith");
        if (plugin == null) {
            if (!absenceLogged) {
                absenceLogged = true;
                logger.info("ArgutusFaith not present - citizen disposition runs without faith knowledge "
                        + "(retried on every call; a later-enabled Faith connects).");
            }
            resolution.transientFailure();
            return false;
        }
        if (!plugin.isEnabled()) {
            resolution.transientFailure(); // still enabling — retry next call
            return false;
        }
        try {
            Method faithOf = plugin.getClass().getMethod("faithOfNpc", UUID.class);
            Method mgr;
            try {
                mgr = plugin.getClass().getMethod("manager");
            } catch (NoSuchMethodException e) {
                mgr = null; // tenets chain unavailable on this build; base seam still live
            }
            this.faithOfNpcMethod = faithOf;
            this.managerMethod = mgr;
            this.faithPlugin = plugin;
            resolution.success();
            return true;
        } catch (NoSuchMethodException e) {
            // ENABLED target without the contract method: genuine
            // signature failure — hard-cache (distinguishing line).
            resolution.genuineFailure();
            logger.warning("ArgutusFaith hook PERMANENTLY failed: enabled ArgutusFaith has no "
                    + "faithOfNpc(UUID) method (" + e.getMessage()
                    + ") - disposition runs faith-blind this session.");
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
            if (manager == null) return List.of(); // transient mid-enable read — never latched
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
     * on the plugin class.
     *
     * 1.4.6 (audit HIGH-1): the probe no longer latches on a transient
     * (it runs only once the base seam is CONNECTED), and an unreadable
     * seam is UNKNOWN to the turning gates, which fail CLOSED — see the
     * class javadoc. A genuinely missing isBlessed method on an enabled
     * Faith IS a completed probe (state 2, hard): the warning below
     * says so, and the gates keep blocking accidental turns rather than
     * silently reading every blessed subject as unblessed.
     */
    private void probeBlessingSeam() {
        if (blessingSeamState != 0 || !resolve()) return;
        try { isBlessedMethod = faithPlugin.getClass().getMethod("isBlessed", UUID.class); }
        catch (NoSuchMethodException e) { isBlessedMethod = null; }
        try { blessingExpiryMethod = faithPlugin.getClass().getMethod("blessingExpiryMillis", UUID.class); }
        catch (NoSuchMethodException e) { blessingExpiryMethod = null; }
        if (isBlessedMethod == null) {
            blessingSeamState = 2;
            logger.warning("ArgutusFaith blessing seam NOT FOUND (no isBlessed(UUID) on enabled "
                    + "ArgutusFaith) - blessing status reads UNKNOWN and the turning gates fail "
                    + "CLOSED (no accidental turning) until the Faith pass ships the seam.");
        } else {
            blessingSeamState = 1;
        }
    }

    /**
     * The subject's blessing status as a tri-state. UNBLESSED is a
     * KNOWN answer — including the case where ArgutusFaith is not
     * installed at all (no Faith, no blessings can exist). UNKNOWN
     * means the seam cannot answer right now (Faith mid-enable, base
     * seam hard-failed, blessing method missing, or the read threw).
     */
    public BlessingStatus blessingStatusOf(UUID subject) {
        if (subject == null) return BlessingStatus.UNKNOWN;
        if (Bukkit.getPluginManager().getPlugin("ArgutusFaith") == null) {
            return BlessingStatus.UNBLESSED; // genuinely absent: no blessing can be in force
        }
        if (!resolve()) return BlessingStatus.UNKNOWN;
        probeBlessingSeam();
        if (blessingSeamState != 1 || isBlessedMethod == null) return BlessingStatus.UNKNOWN;
        try {
            Object v = isBlessedMethod.invoke(faithPlugin, subject);
            if (v instanceof Boolean b) return b ? BlessingStatus.BLESSED : BlessingStatus.UNBLESSED;
            return BlessingStatus.UNKNOWN;
        } catch (ReflectiveOperationException e) {
            return BlessingStatus.UNKNOWN; // per-call failure — not latched, gates fail closed meanwhile
        }
    }

    /**
     * The turning-gate read (Door 3 accidental turning, Door 4 rite):
     * true unless the subject is KNOWN unblessed. Fail-closed on any
     * seam that cannot answer.
     */
    public boolean blessingBlocksTurning(UUID subject) {
        return blocksTurning(blessingStatusOf(subject));
    }

    /** True only while the subject holds a KNOWN live Faith blessing. Display/status contract. */
    public boolean isBlessed(UUID subject) {
        return blessingStatusOf(subject) == BlessingStatus.BLESSED;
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

    // --------------------------------------------------- relapse seam (1.4.1)

    /**
     * THE RELAPSE SEAM (FAITH-SPEC §F13.7 R49). Faith owns the deadline clock,
     * the stage ladder and the record; Races only READS the stage and applies
     * stage traits. CONTRACT consumed (ArgutusFaith 1.2.0, exact):
     *   ArgutusFaith#cureStateOf(UUID) -> String
     *       (NONE | UNCONFIRMED | CONFIRMED | LAPSED | VAMPIRE_AGAIN)
     *   ArgutusFaith#manager() -> FaithManager#pilgrimState(String)
     *       with key "P:<uuid>" -> PilgrimState#relapseStage() -> int,
     *       PilgrimState#cureState() -> String
     * There is NO relapseStage getter on the ArgutusFaith plugin class in
     * 1.2.0 — the stage lives only on the pilgrim record, reached through
     * manager().pilgrimState(...), the same manager() chain tenetsOf uses.
     * Unreadable seam = -1 (apply NOTHING) and a one-time warning.
     *
     * 1.4.6 (audit HIGH-1): each part of the probe latches only when it
     * COMPLETES. The pre-1.4.6 probe set one probed flag up front, so a
     * null manager() at first touch (Faith mid-enable) left the pilgrim
     * chain null forever; now a null manager leaves that part unprobed
     * and the next read retries it.
     */
    private void probeRelapseSeam() {
        if (!resolve()) return;
        if (!cureStateSeamDone) {
            try { cureStateMethod = faithPlugin.getClass().getMethod("cureStateOf", UUID.class); }
            catch (NoSuchMethodException e) { cureStateMethod = null; }
            cureStateSeamDone = true; // found, or genuinely absent on an enabled Faith
        }
        if (!pilgrimSeamDone) {
            if (managerMethod == null) {
                pilgrimSeamDone = true; // no manager() chain on this build — genuinely absent
            } else {
                try {
                    Object manager = managerMethod.invoke(faithPlugin);
                    if (manager != null) {
                        Method psm = manager.getClass().getMethod("pilgrimState", String.class);
                        Object probe = psm.invoke(manager, "P:00000000-0000-0000-0000-000000000000");
                        // probe is null for an unknown person; resolve the stage
                        // getter off PilgrimState's class name instead when null.
                        Class<?> stateClass = probe != null ? probe.getClass()
                                : Class.forName("com.argutus.faith.model.PilgrimState");
                        Method stage = stateClass.getMethod("relapseStage");
                        this.pilgrimStateMethod = psm;
                        this.stateRelapseStageMethod = stage;
                        pilgrimSeamDone = true;
                    }
                    // manager still null (mid-enable): leave unprobed — retry next read.
                } catch (NoSuchMethodException | ClassNotFoundException e) {
                    pilgrimStateMethod = null;
                    stateRelapseStageMethod = null;
                    pilgrimSeamDone = true; // genuinely absent on an enabled Faith
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // Invocation still failing (mid-enable): leave unprobed — retry next read.
                }
            }
        }
        if (cureStateSeamDone && pilgrimSeamDone && !relapseAbsenceWarned
                && cureStateMethod == null && stateRelapseStageMethod == null) {
            relapseAbsenceWarned = true;
            logger.warning("ArgutusFaith relapse seam NOT FOUND (no cureStateOf(UUID) and no "
                    + "manager().pilgrimState(String).relapseStage()) - relapse stage traits "
                    + "apply nothing until the Faith exposure is readable.");
        }
    }

    /** Faith's cure state for the player, or null when the seam is unreadable. */
    public String cureStateOf(UUID subject) {
        if (subject == null || !resolve()) return null;
        probeRelapseSeam();
        if (cureStateMethod == null) return null;
        try {
            Object v = cureStateMethod.invoke(faithPlugin, subject);
            return v == null ? null : String.valueOf(v);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /**
     * Faith's current relapse stage (0..4) for the player, or -1 when the
     * seam cannot be read (caller applies nothing). VAMPIRE_AGAIN and
     * WEREWOLF_AGAIN (Faith 1.2.18) both read 4
     * even if the record's stage read fails; a non-UNCONFIRMED cure state
     * reads 0.
     */
    public int relapseStageOf(UUID subject) {
        if (subject == null || !resolve()) return -1;
        probeRelapseSeam();
        String cureState = cureStateOf(subject);
        if (isFullRelapseState(cureState)) return 4;
        if (cureState != null && !"UNCONFIRMED".equals(cureState)) return 0;
        if (pilgrimStateMethod == null || stateRelapseStageMethod == null || managerMethod == null) {
            return cureState == null ? -1 : 0;
        }
        try {
            Object manager = managerMethod.invoke(faithPlugin);
            if (manager == null) return -1;
            Object state = pilgrimStateMethod.invoke(manager, "P:" + subject);
            if (state == null) return cureState == null ? -1 : 0;
            Object v = stateRelapseStageMethod.invoke(state);
            return v instanceof Number n ? SubraceLogic.clampRelapseStage(n.intValue()) : -1;
        } catch (ReflectiveOperationException e) {
            return -1;
        }
    }

    // --------------------------------------------------- morph seam (1.4.17)

    /** One registered temple of a church (Faith's Temple, flattened): its religion + "world;x;y;z" location ref. */
    public record TempleInfo(String religionId, String locRef) {}

    /** One church (Faith's Religion, flattened): founder identity + the §F14 vampire-founder stamp. */
    public record ReligionInfo(String id, String name, String founderType, String founderId,
                               boolean founderVampire) {}

    /**
     * THE MORPH SEAM (1.4.17): Races reads Faith's CHURCHES for the
     * morph rite, founder designation, vampire-church bestowal and
     * beacons. CONTRACT consumed (ArgutusFaith 1.2.13, exact):
     *   ArgutusFaith#manager() -> FaithManager#temples() -> List<Temple>
     *       Temple#religionId() -> String, Temple#locRef() -> String
     *   FaithManager#nearestTempleTo(Location) -> Temple
     *   FaithManager#religion(String) -> Religion
     *       Religion#founderType() / #founderId() / #founderStamped() / #name()
     * Same resolution discipline as every seam here: probes run only
     * once the base seam is CONNECTED, latch only when they COMPLETE
     * (method found, or genuinely absent on an enabled Faith), and an
     * unreadable seam answers empty/null — the morph rite then simply
     * finds no church, and no other morph channel depends on Faith.
     */
    private Method templesMethod;
    private Method nearestTempleMethod;
    private Method templeReligionIdMethod;
    private Method templeLocRefMethod;
    private boolean morphTempleSeamDone;
    private Method religionFounderTypeMethod;
    private Method religionFounderIdMethod;
    private Method religionFounderStampedMethod;
    private Method religionNameMethod;
    private boolean morphReligionSeamDone;
    private boolean morphAbsenceWarned;

    private void probeMorphSeam() {
        if (!resolve()) return;
        if (!morphTempleSeamDone) {
            if (managerMethod == null) {
                morphTempleSeamDone = true; // no manager() chain on this build — genuinely absent
            } else {
                try {
                    Object manager = managerMethod.invoke(faithPlugin);
                    if (manager != null) {
                        Method tm = manager.getClass().getMethod("temples");
                        Method ntm;
                        try { ntm = manager.getClass().getMethod("nearestTempleTo",
                                org.bukkit.Location.class); }
                        catch (NoSuchMethodException e) { ntm = null; }
                        // Temple's own getters resolve off the class name —
                        // the pilgrim-probe pattern (a live list may be empty).
                        Class<?> templeClass = Class.forName("com.argutus.faith.model.Temple");
                        Method rid = templeClass.getMethod("religionId");
                        Method lref = templeClass.getMethod("locRef");
                        this.templesMethod = tm;
                        this.nearestTempleMethod = ntm;
                        this.templeReligionIdMethod = rid;
                        this.templeLocRefMethod = lref;
                        morphTempleSeamDone = true;
                    }
                    // manager still null (mid-enable): leave unprobed — retry next read.
                } catch (NoSuchMethodException | ClassNotFoundException e) {
                    morphTempleSeamDone = true; // genuinely absent on an enabled Faith
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // Invocation still failing (mid-enable): leave unprobed.
                }
            }
        }
        if (!morphReligionSeamDone) {
            if (managerMethod == null) {
                morphReligionSeamDone = true;
            } else {
                try {
                    Object manager = managerMethod.invoke(faithPlugin);
                    if (manager != null) {
                        if (religionMethod == null) {
                            religionMethod = manager.getClass().getMethod("religion", String.class);
                        }
                        Class<?> religionClass = Class.forName("com.argutus.faith.model.Religion");
                        this.religionFounderTypeMethod = religionClass.getMethod("founderType");
                        this.religionFounderIdMethod = religionClass.getMethod("founderId");
                        this.religionFounderStampedMethod = religionClass.getMethod("founderStamped");
                        this.religionNameMethod = religionClass.getMethod("name");
                        morphReligionSeamDone = true;
                    }
                } catch (NoSuchMethodException | ClassNotFoundException e) {
                    morphReligionSeamDone = true; // genuinely absent on an enabled Faith
                } catch (ReflectiveOperationException | RuntimeException e) {
                    // leave unprobed — retry next read
                }
            }
        }
        if (morphTempleSeamDone && morphReligionSeamDone && !morphAbsenceWarned
                && templesMethod == null && religionMethod == null) {
            morphAbsenceWarned = true;
            logger.warning("ArgutusFaith morph seam NOT FOUND (no manager().temples() / religion(String)) - "
                    + "the morph rite, church traits and beacons have no churches to read until the seam is readable.");
        }
    }

    private TempleInfo flattenTemple(Object temple) {
        if (temple == null || templeReligionIdMethod == null || templeLocRefMethod == null) return null;
        try {
            Object rid = templeReligionIdMethod.invoke(temple);
            Object lref = templeLocRefMethod.invoke(temple);
            if (rid == null) return null;
            return new TempleInfo(String.valueOf(rid), lref == null ? "" : String.valueOf(lref));
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** Every registered temple of every church (empty when the seam cannot answer). */
    public List<TempleInfo> temples() {
        if (!resolve()) return List.of();
        probeMorphSeam();
        if (templesMethod == null || managerMethod == null) return List.of();
        try {
            Object manager = managerMethod.invoke(faithPlugin);
            if (manager == null) return List.of();
            Object v = templesMethod.invoke(manager);
            if (v instanceof List<?> list) {
                java.util.List<TempleInfo> out = new java.util.ArrayList<>();
                for (Object t : list) {
                    TempleInfo info = flattenTemple(t);
                    if (info != null) out.add(info);
                }
                return out;
            }
            return List.of();
        } catch (ReflectiveOperationException e) {
            return List.of();
        }
    }

    /** The church whose temple stands nearest the location (Faith's own temple radius rules), or null. */
    public TempleInfo nearestTemple(org.bukkit.Location loc) {
        if (loc == null || !resolve()) return null;
        probeMorphSeam();
        if (nearestTempleMethod == null || managerMethod == null) return null;
        try {
            Object manager = managerMethod.invoke(faithPlugin);
            if (manager == null) return null;
            return flattenTemple(nearestTempleMethod.invoke(manager, loc));
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** One church's founder facts (the morph rite/designation/bestowal reads), or null when unreadable. */
    public ReligionInfo religionInfo(String religionId) {
        if (religionId == null || religionId.isBlank() || !resolve()) return null;
        probeMorphSeam();
        if (religionMethod == null || managerMethod == null || religionFounderIdMethod == null) return null;
        try {
            Object manager = managerMethod.invoke(faithPlugin);
            if (manager == null) return null;
            Object religion = religionMethod.invoke(manager, religionId);
            if (religion == null) return null;
            Object type = religionFounderTypeMethod.invoke(religion);
            Object fid = religionFounderIdMethod.invoke(religion);
            Object stamp = religionFounderStampedMethod.invoke(religion);
            Object name = religionNameMethod.invoke(religion);
            return new ReligionInfo(religionId,
                    name == null ? religionId : String.valueOf(name),
                    type == null ? "" : String.valueOf(type),
                    fid == null ? "" : String.valueOf(fid),
                    Boolean.TRUE.equals(stamp));
        } catch (ReflectiveOperationException e) {
            return null;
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
