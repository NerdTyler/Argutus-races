package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import com.argutus.races.hook.FaithHook;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Runs every engine tick (default 2s). Reconciles conditional potion effects
 * and applies the slow environmental mechanics: sun damage, water acid,
 * dry-out, flight gating, photosynthesis, Verdant Presence.
 *
 * SPEC anchors: the per-race sheets (SPEC "Elf".."Treant"), the Vampire
 * overlay + bespoke variants (SPEC "Subraces", "BESPOKE VARIANTS"), and
 * the relapse ladder (FAITH-SPEC §F13.7, polled via FaithHook).
 */
public class EffectsEngine implements Runnable {

    private final ArgutusRaces plugin;
    private final Random random = new Random();

    private final Map<UUID, Long> dryMillis = new HashMap<>();       // merfolk
    private final Map<UUID, Integer> photoSeconds = new HashMap<>(); // treant
    private final Map<UUID, Integer> flightSeconds = new HashMap<>();// aarakocra
    private final Map<UUID, Long> lastGateMessage = new HashMap<>(); // aarakocra msg throttle
    private final java.util.Set<UUID> wardWarned = new java.util.HashSet<>();  // blood demon
    private final java.util.Set<UUID> wardWasActive = new java.util.HashSet<>(); // blood demon

    public EffectsEngine(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        var cfg = plugin.getConfig();
        RaceManager manager = plugin.getRaceManager();

        // RELAPSE POLL (1.4.1, \u00a7F13.7): Faith owns the clock/stage; read it
        // on this existing tick for every online player. No new threads.
        for (Player online : Bukkit.getOnlinePlayers()) pollRelapse(online);

        // Consented turnings whose period has run out take hold now.
        for (UUID turned : manager.completeDueTurnings()) {
            Player target = Bukkit.getPlayer(turned);
            UUID sire = manager.sireOf(turned);
            boolean wolf = manager.isWerewolf(turned);
            if (target != null) {
                target.sendMessage(Component.text(wolf
                        ? "The turning takes hold. You are a werewolf now — the moon is yours, "
                                + "and on full-moon nights the wolf takes you. Only a faith rite at a church can lift it."
                        : "The turning takes hold. You are a vampire now — the night is yours, "
                                + "the sun is not. Only a faith rite at a church can lift it.",
                        wolf ? NamedTextColor.GOLD : NamedTextColor.DARK_RED));
            }
            if (sire != null) {
                Player sirePlayer = Bukkit.getPlayer(sire);
                if (sirePlayer != null) {
                    sirePlayer.sendMessage(Component.text(
                            "Your progeny rises: the turning is complete.",
                            wolf ? NamedTextColor.GOLD : NamedTextColor.DARK_RED));
                }
                plugin.getAnnalsHook().record("TURNING",
                        nameOf(sire) + " turned " + nameOf(turned) + ", who now carries the "
                                + (wolf ? "Werewolf" : "Vampire") + " subrace.");
            }
        }

        // DOOR 3 staged onsets whose final stage has landed take hold now.
        for (UUID turned : manager.completeDueOnsets()) {
            Player target = Bukkit.getPlayer(turned);
            boolean wolf = manager.isWerewolf(turned);
            if (target != null) {
                target.sendMessage(Component.text(wolf
                        ? "The fever completes its work. You are a werewolf now — turned by "
                                + "accident, under a wolf's teeth. Only a faith rite at a church can lift it, "
                                + "and that cure stays provisional until a confirmation pilgrimage seals it."
                        : "The sickness completes its work. You are a vampire now — turned by "
                                + "accident, at a feeding. Only a faith rite at a church can lift it, "
                                + "and that cure stays provisional until a confirmation pilgrimage seals it.",
                        wolf ? NamedTextColor.GOLD : NamedTextColor.DARK_RED));
            }
            plugin.getAnnalsHook().record("ACCIDENTAL_TURNING",
                    nameOf(turned) + " completed an accidental onset and now carries the "
                            + (wolf ? "Werewolf" : "Vampire")
                            + " subrace (sire: " + nameOf(manager.sireOf(turned)) + ", ACCIDENTAL).");
        }
        // Citizen onsets: completion writes the onset's subrace onto the NPCs record.
        for (var due : manager.dueCitizenOnsets()) {
            if (plugin.getNpcsHook().setCitizenSubrace(due.getKey(), due.getValue().subraceOrVampire().name())) {
                manager.completeCitizenOnset(due.getKey());
                plugin.getAnnalsHook().record("ACCIDENTAL_TURNING",
                        "A citizen completed an accidental onset and now carries the "
                                + due.getValue().subraceOrVampire().getDisplayName() + " subrace "
                                + "(sire recorded, ACCIDENTAL).");
            }
        }

        for (Player player : Bukkit.getOnlinePlayers()) {
            Race race = manager.getRace(player);
            if (race == null) continue;
            if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) {
                manager.reconcileEffects(player, Map.of());
                continue;
            }

            Map<PotionEffectType, Integer> desired = new HashMap<>();
            Location loc = player.getLocation();

            switch (race) {
                case ELF -> {
                    if (WorldState.isDark(player, plugin)) {
                        desired.put(PotionEffectType.NIGHT_VISION, 0);
                    }
                    if (loc.getY() < cfg.getDouble("elf.fatigue-below-y", 0)) {
                        desired.put(PotionEffectType.MINING_FATIGUE, 0);
                    }
                }
                case DWARF -> {
                    if (loc.getY() < cfg.getDouble("dwarf.haste-below-y", 40)) {
                        desired.put(PotionEffectType.HASTE, 0);
                    }
                    if (loc.getY() < cfg.getDouble("dwarf.nightvision-below-y", 30)) {
                        desired.put(PotionEffectType.NIGHT_VISION, 0);
                    }
                }
                case VAMPIRE -> {
                    // Night Vision is permanent for vampires (day, night, caves).
                    // Strength and Speed stay night-gated — except in the
                    // Nether, where the package reads always-on (NETHER RULE).
                    desired.put(PotionEffectType.NIGHT_VISION, 0);
                    if (WorldState.isNight(player, plugin)
                            || player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER) {
                        desired.put(PotionEffectType.STRENGTH, 0);
                        desired.put(PotionEffectType.SPEED, 0);
                    }
                    handleVampireSun(player);
                }
                case WEREWOLF -> {
                    // Legacy base-WEREWOLF record: the moon package runs
                    // in its switch case, as the legacy VAMPIRE case does
                    // (the subrace overlay below skips base rows). No sun.
                    if (WorldState.isNight(player, plugin)
                            || player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER) {
                        desired.put(PotionEffectType.STRENGTH, 0);
                        desired.put(PotionEffectType.SPEED, 0);
                        desired.put(PotionEffectType.NIGHT_VISION, 0);
                    }
                    handleFullMoon(player);
                }
                case ORC -> {
                    var max = player.getAttribute(org.bukkit.attribute.Attribute.GENERIC_MAX_HEALTH);
                    double maxHealth = max != null ? max.getValue() : 20.0;
                    if (player.getHealth() <= maxHealth / 2.0) {
                        desired.put(PotionEffectType.RESISTANCE, 0);
                    }
                }
                case TIEFLING -> {
                    if (WorldState.isDark(player, plugin)) {
                        desired.put(PotionEffectType.NIGHT_VISION, 0);
                    }
                    handleTieflingFreeze(player);
                }
                case MERFOLK -> {
                    desired.put(PotionEffectType.WATER_BREATHING, 0);
                    handleMerfolk(player, desired);
                }
                case DEMON -> {
                    desired.put(PotionEffectType.FIRE_RESISTANCE, 0);
                    if (player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER) {
                        desired.put(PotionEffectType.STRENGTH, 0);
                    }
                    if (WorldState.isColdBiome(player)) {
                        desired.put(PotionEffectType.SLOWNESS, 0);
                    }
                    handleDemonWater(player);
                }
                case AARAKOCRA -> {
                    if (loc.getY() < cfg.getDouble("aarakocra.weakness-below-y", 20)) {
                        desired.put(PotionEffectType.WEAKNESS, 0);
                    }
                    handleAarakocraFlight(player);
                    if (!player.isOnGround() && !player.isFlying() && player.getFallDistance() > 2.0f) {
                        desired.put(PotionEffectType.SLOW_FALLING, 0);
                    }
                }
                case TREANT -> {
                    if (WorldState.isRainingOn(player)) {
                        desired.put(PotionEffectType.REGENERATION, 0);
                    }
                    if (manager.isCursedTreant(player.getUniqueId())) {
                        // The curse REPLACED the treant's feeding loop and its
                        // presence: moonlight for sunlight, grave bloom for verdant.
                        handleMoonlight(player);
                        handleGraveBloom(player);
                    } else {
                        handlePhotosynthesis(player);
                        handleVerdantPresence(player);
                    }
                }
                default -> {
                }
            }

            // ------------------------------------------ relapse stage traits
            // A cured-unconfirmed player in relapse (Faith's stage, polled
            // above) who does NOT yet carry the subrace: stages 1-3 apply
            // progressively; stage 4 was already restored by pollRelapse.
            if (!manager.isVampire(player) && race != Race.VAMPIRE) {
                applyRelapseTraits(player, desired, manager);
            }

            // ------------------------------------------ vampire subrace overlay
            // The package layers ON TOP of the host race (SPEC conflict table:
            // subrace wins sunlight, sleep, night senses, feeding). A legacy
            // base-VAMPIRE record already ran the package in its switch case.
            if (manager.isVampire(player) && race != Race.VAMPIRE) {
                applyVampireOverlay(player, desired);
            }

            // ------------------------------------------ werewolf subrace overlay
            // The moon package layers ON TOP of the host race (SPEC
            // conflict table, werewolf section): night senses and the
            // night package are the subrace's; the Nether reads always-on
            // exactly as it does for vampires. NO sunlight damage, ever.
            if (manager.isWerewolf(player)) {
                applyWerewolfOverlay(player, desired);
                handleFullMoon(player);
            } else if (race != Race.WEREWOLF) {
                manager.setWolfForced(player.getUniqueId(), false);
            }
            if (manager.isBloodDemon(player.getUniqueId())) {
                handleWardMessaging(player);
            }

            manager.reconcileEffects(player, desired);
        }

        manager.cleanupProvoked();
        plugin.getSpellManager().tickThralls();
        plugin.getSpellManager().tickPack();
    }

    /**
     * The werewolf package over a host race (1.4.23): at night —
     * Strength I, Speed I, Night Vision; in the Nether the package
     * reads ALWAYS-ON (the vampire's Nether rule, mirrored). Hunger
     * draining faster at night lives in RaceListener's drain table.
     */
    private void applyWerewolfOverlay(Player player, Map<PotionEffectType, Integer> desired) {
        boolean nether = player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER;
        if (WerewolfLogic.nightPackageActive(WorldState.isNight(player, plugin), nether)) {
            desired.put(PotionEffectType.STRENGTH, 0);
            desired.put(PotionEffectType.SPEED, 0);
            desired.put(PotionEffectType.NIGHT_VISION, 0);
        }
    }

    /**
     * THE FULL MOON (1.4.23, load-bearing): at dusk on a full-moon
     * night the werewolf is FORCED into wolf form — the engine sets
     * the forced flag (unmorph refused, guards read the wolf as
     * hostile, sleep refused that night) and puts the shape on if it
     * is not already worn. At dawn the flag clears; the FORM REMAINS
     * until the player sheds it voluntarily (WerewolfLogic's dawn
     * rule). Worlds without a sky (Nether/End) never force.
     */
    private void handleFullMoon(Player player) {
        RaceManager manager = plugin.getRaceManager();
        UUID uuid = player.getUniqueId();
        org.bukkit.World world = player.getWorld();
        boolean forcedNow = WerewolfLogic.forced(
                WerewolfLogic.skyOf(world.getEnvironment().name()), world.getFullTime(),
                plugin.getConfig().getLong("vampire.night-start", 13000L),
                plugin.getConfig().getLong("vampire.night-end", 23000L));
        boolean wasForced = manager.isWolfForced(uuid);
        if (forcedNow && !wasForced) {
            player.sendMessage(Component.text(
                    "The full moon rises — the wolf takes you. You cannot shed the shape, "
                            + "or sleep, until dawn.", NamedTextColor.GOLD));
        }
        if (!forcedNow && wasForced) {
            player.sendMessage(Component.text(
                    "Dawn breaks the moon's hold. The shape is yours to shed now.",
                    NamedTextColor.GOLD));
        }
        manager.setWolfForced(uuid, forcedNow);
        if (forcedNow && plugin.getMorphManager() != null
                && plugin.getMorphManager().activeForm(uuid) != MorphForm.WOLF) {
            plugin.getMorphManager().forceWolfForm(player);
        }
    }

    /**
     * RELAPSE POLL (1.4.1): reads Faith's stage for one player (login + tick
     * callers), caches it on RaceManager, and at stage 4 performs the full
     * restore through RaceManager.restoreVampire \u2014 the same call Faith
     * itself makes; idempotent, so a double restore is a no-op success.
     * An unreadable seam (-1) applies NOTHING (stage cache cleared).
     */
    public void pollRelapse(Player player) {
        RaceManager manager = plugin.getRaceManager();
        UUID uuid = player.getUniqueId();
        if (manager.isVampire(uuid) || manager.isWerewolf(uuid)) { manager.updateRelapseStage(uuid, 0); return; }
        int stage = plugin.getFaithHook().relapseStageOf(uuid);
        if (stage < 0) { manager.updateRelapseStage(uuid, 0); return; }
        if (stage >= 4) {
            // Faith 1.2.18 names the relapsing curse (WEREWOLF_AGAIN):
            // restore THAT subrace through its mirror seam.
            boolean wolfRelapse = "WEREWOLF".equals(FaithHook.fullRelapseSubrace(
                    plugin.getFaithHook().cureStateOf(uuid)));
            boolean restored = wolfRelapse ? manager.restoreWerewolf(uuid) : manager.restoreVampire(uuid);
            if (restored) {
                player.sendMessage(Component.text(wolfRelapse
                        ? "FULL RELAPSE \u2014 the lycanthropy has returned in full. Only a fresh faith cure starts over."
                        : "FULL RELAPSE \u2014 the vampirism has returned in full. Only a fresh faith cure starts over.",
                        NamedTextColor.DARK_RED));
                plugin.getAnnalsHook().record("RELAPSE_RESTORE",
                        nameOf(uuid) + " fully relapsed: the " + (wolfRelapse ? "Werewolf" : "Vampire")
                                + " subrace was restored (RELAPSE).");
            }
            manager.updateRelapseStage(uuid, 0);
            return;
        }
        manager.updateRelapseStage(uuid, stage);
    }

    /**
     * RELAPSE STAGE TRAITS (\u00a7F13.7 ladder, Races side): stage 1 THE STIRRING
     * = the night package; stage 3 THE SHADOW adds the sun axis (sleep and
     * phantom rules live in RaceListener's bed gate, keyed on the same
     * stage cache; stage 2's feeding lives in the listener's feed/food
     * gates). The Blood Demon sun sheet applies when the host race is
     * DEMON \u2014 the variant the full restore will re-apply.
     */
    private void applyRelapseTraits(Player player, Map<PotionEffectType, Integer> desired, RaceManager manager) {
        UUID uuid = player.getUniqueId();
        if (manager.relapseNightPackage(uuid)) {
            desired.put(PotionEffectType.NIGHT_VISION, 0);
            boolean nether = player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER;
            if (nether || WorldState.isNight(player, plugin)) {
                desired.put(PotionEffectType.STRENGTH, 0);
                desired.put(PotionEffectType.SPEED, 0);
            }
        }
        // The sun axis is the VAMPIRE's curse: a werewolf-only relapse
        // never takes sunlight traits (werewolves take none, ever).
        boolean wolfOnly = manager.hasWerewolfHistory(uuid) && !manager.hasVampireHistory(uuid);
        if (manager.relapseSunAxis(uuid) && !wolfOnly) {
            if (manager.getRace(player) == Race.DEMON) handleBloodDemonSun(player);
            else handleVampireSun(player);
        }
    }

    private String nameOf(UUID uuid) {
        String name = Bukkit.getOfflinePlayer(uuid).getName();
        return name != null ? name : uuid.toString();
    }

    // -------------------------------------------------------------- vampire

    /**
     * The vampire package over a host race (SPEC conflict table). Night
     * senses and the night package are the subrace's; THE NETHER RULE
     * (Tyler 2026-11-27): in the Nether the night package reads ALWAYS-ON
     * for any vampire — it is the vampire's native dark.
     */
    private void applyVampireOverlay(Player player, Map<PotionEffectType, Integer> desired) {
        desired.put(PotionEffectType.NIGHT_VISION, 0);
        boolean nether = player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER;
        if (nether || WorldState.isNight(player, plugin)) {
            desired.put(PotionEffectType.STRENGTH, 0);
            desired.put(PotionEffectType.SPEED, 0);
        }
        if (plugin.getRaceManager().isBloodDemon(player.getUniqueId())) {
            handleBloodDemonSun(player);
        } else {
            handleVampireSun(player);
        }
    }

    private void handleVampireSun(Player player) {
        // Damage over time in direct sun. NO ignition, ever: fire ticks are
        // actively zeroed so the burn reads as withering, not burning.
        player.setFireTicks(0);
        if (!WorldState.inDirectSunlight(player)) return;
        if (player.isInWater()) return;
        if (WorldState.isRainingOn(player)) return;
        if (player.getInventory().getHelmet() != null) return;
        applySunDamage(player);
    }

    /** The shared sun-damage tail: configured per-tick damage, softened by a failed cure. */
    private void applySunDamage(Player player) {
        // DESIGN CHANGE (Tyler's ruling, 2026-12-05 — supersedes the
        // 1.4.17 line "bat shape is no sun shelter"): a vampire in an
        // active morph form is SUN-RESISTANT. The burn does not apply
        // at all — neither to the player's hearts nor as a drain on
        // the form's health pool. The skip lives in this shared tail
        // so every sun path (the vampire overlay, the relapse sun
        // axis, the blood demon sheet) honors it identically.
        // Un-morphed vampires burn exactly as designed.
        if (plugin.getMorphManager().isMorphed(player.getUniqueId())) return;
        double dmg = plugin.getConfig().getDouble("vampire.sun-damage-per-tick", 1.0)
                * plugin.getRaceManager().sunDamageFactor(player.getUniqueId());
        if (dmg > 0) {
            player.damage(dmg);
        }
    }

    /**
     * BLOOD DEMON sun axis (its sheet): the sun burns exactly as for any
     * vampire — sun damage is NOT fire damage, so the Demon's immunity does
     * not apply. Refuges: shade and helmet as standard; LAVA is its free
     * refuge (the element swaps); WATER shelters it only while the
     * blood-ward lasts — its daylight shelter in water is blood-priced.
     */
    private void handleBloodDemonSun(Player player) {
        player.setFireTicks(0);
        if (!WorldState.inDirectSunlight(player)) return;
        if (player.isInLava()) return;
        if (player.isInWater() && plugin.getRaceManager().isWarded(player.getUniqueId())) return;
        if (WorldState.isRainingOn(player)) return;
        if (player.getInventory().getHelmet() != null) return;
        applySunDamage(player);
    }

    /**
     * BLOOD-WARD visibility (Blood Demon sheet): the ward's state is never a
     * surprise — a warning pulse as it runs out, a clear word when it ends.
     */
    private void handleWardMessaging(Player player) {
        RaceManager manager = plugin.getRaceManager();
        UUID uuid = player.getUniqueId();
        long now = System.currentTimeMillis();
        long expiry = manager.wardExpiryOf(uuid);
        long warnMillis = plugin.getConfig().getLong("blood-demon.ward-warn-seconds", 30L) * 1000L;
        if (SubraceLogic.wardActive(now, expiry)) {
            wardWasActive.add(uuid);
            if (SubraceLogic.wardWarnDue(now, expiry, warnMillis) && wardWarned.add(uuid)) {
                player.sendActionBar(Component.text(
                        "The blood-ward fades — water will be acid again in under "
                                + plugin.getConfig().getLong("blood-demon.ward-warn-seconds", 30L) + "s.",
                        NamedTextColor.RED));
            }
        } else {
            wardWarned.remove(uuid);
            if (wardWasActive.remove(uuid)) {
                player.sendActionBar(Component.text(
                        "The blood-ward is gone. Water is acid again.", NamedTextColor.RED));
            }
        }
    }

    // ------------------------------------------------------------- tiefling

    private void handleTieflingFreeze(Player player) {
        // Freezes twice as fast in powder snow: vanilla adds freeze ticks while
        // standing in it; we add a matching amount each engine cycle.
        Block feet = player.getLocation().getBlock();
        Block eyes = player.getEyeLocation().getBlock();
        if (feet.getType() == Material.POWDER_SNOW || eyes.getType() == Material.POWDER_SNOW) {
            int add = (int) plugin.getConfig().getLong("engine.tick-period-ticks", 40L);
            player.setFreezeTicks(Math.min(player.getMaxFreezeTicks(), player.getFreezeTicks() + add));
        }
    }

    // -------------------------------------------------------------- merfolk

    private void handleMerfolk(Player player, Map<PotionEffectType, Integer> desired) {
        var cfg = plugin.getConfig();
        UUID uuid = player.getUniqueId();
        long tickMillis = cfg.getLong("engine.tick-period-ticks", 40L) * 50L;

        if (player.isInWater()) {
            dryMillis.put(uuid, 0L);
            desired.put(PotionEffectType.NIGHT_VISION, 0);
            if (WorldState.isOceanBiome(player)) {
                desired.put(PotionEffectType.DOLPHINS_GRACE, 0);
            }
            // rivers/lakes: no Dolphin's Grace (partial tier) - breathing and
            // vision above still apply, and immersion reset the clock.
        } else if (WorldState.isRainingOn(player)) {
            // Rain pauses the dry-out clock (never resets it) + Speed I on land.
            desired.put(PotionEffectType.SPEED, 0);
        } else {
            long dry = dryMillis.getOrDefault(uuid, 0L) + tickMillis;
            dryMillis.put(uuid, dry);
            long limit = cfg.getLong("merfolk.dry-out-seconds", 300L) * 1000L;
            if (dry >= limit) {
                desired.put(PotionEffectType.WEAKNESS, 0);
                desired.put(PotionEffectType.SLOWNESS, 0);
            }
        }
    }

    /** Called by Tidal Surge: the wave resets the dry-out clock. */
    public void resetDryOut(UUID uuid) {
        dryMillis.put(uuid, 0L);
    }

    public void forgetPlayer(UUID uuid) {
        dryMillis.remove(uuid);
        photoSeconds.remove(uuid);
        flightSeconds.remove(uuid);
        lastGateMessage.remove(uuid);
        wardWarned.remove(uuid);
        wardWasActive.remove(uuid);
    }

    // ---------------------------------------------------------------- demon

    private void handleDemonWater(Player player) {
        // BLOOD-WARD: a Blood Demon who has drunk blood is water-tolerant
        // while the ward lasts; unwarded, water is acid exactly as the
        // Demon parent trait says (rain included).
        if (plugin.getRaceManager().isBloodDemon(player.getUniqueId())
                && plugin.getRaceManager().isWarded(player.getUniqueId())) {
            return;
        }
        boolean wet = player.isInWater() || WorldState.isRainingOn(player);
        if (!wet) return;
        double dmg = plugin.getConfig().getDouble("demon.water-damage-per-tick", 1.0);
        if (dmg > 0) {
            // 1.4.17: the plugin's own burn, like the sun's (see applySunDamage).
            player.damage(dmg);
        }
    }

    // ------------------------------------------------------------ aarakocra

    private void handleAarakocraFlight(Player player) {
        var cfg = plugin.getConfig();
        UUID uuid = player.getUniqueId();

        boolean heavyArmor = hasHeavyArmor(player);
        boolean rainedOut = WorldState.isRainingOn(player);
        boolean starving = player.getFoodLevel() <= cfg.getInt("aarakocra.flight-min-food", 2);
        boolean canFly = !heavyArmor && !rainedOut && !starving;

        if (!canFly) {
            if (player.isFlying()) {
                player.setFlying(false);
                gateMessage(player, heavyArmor ? "Your armor is too heavy to fly."
                        : rainedOut ? "Rain soaks your wings - you cannot fly."
                        : "You are too hungry to fly.");
            }
            if (player.getAllowFlight()) player.setAllowFlight(false);
            flightSeconds.remove(uuid);
            return;
        }
        if (!player.getAllowFlight()) player.setAllowFlight(true);

        if (player.isFlying()) {
            int secondsPerFood = Math.max(1, cfg.getInt("aarakocra.flight-seconds-per-food", 3));
            int accumulated = flightSeconds.getOrDefault(uuid, 0) + 2; // engine tick = 2s
            if (accumulated >= secondsPerFood) {
                accumulated = 0;
                if (player.getSaturation() > 0) {
                    player.setSaturation(Math.max(0, player.getSaturation() - 1.0f));
                } else if (player.getFoodLevel() > 0) {
                    player.setFoodLevel(player.getFoodLevel() - 1);
                }
            }
            flightSeconds.put(uuid, accumulated);
        } else {
            flightSeconds.remove(uuid);
        }
    }

    private boolean hasHeavyArmor(Player player) {
        for (org.bukkit.inventory.ItemStack piece : player.getInventory().getArmorContents()) {
            if (piece == null) continue;
            String name = piece.getType().name();
            if (name.startsWith("DIAMOND_") || name.startsWith("NETHERITE_")) return true;
        }
        return false;
    }

    private void gateMessage(Player player, String text) {
        long now = System.currentTimeMillis();
        long last = lastGateMessage.getOrDefault(player.getUniqueId(), 0L);
        if (now - last < 5000L) return;
        lastGateMessage.put(player.getUniqueId(), now);
        player.sendActionBar(Component.text(text, NamedTextColor.RED));
    }

    // --------------------------------------------------------------- treant

    private void handlePhotosynthesis(Player player) {
        UUID uuid = player.getUniqueId();
        if (!WorldState.inDirectSunlight(player)) {
            photoSeconds.put(uuid, 0);
            return;
        }
        int per = Math.max(1, plugin.getConfig().getInt("treant.photosynthesis-seconds-per-food", 8));
        int accumulated = photoSeconds.getOrDefault(uuid, 0) + 2;
        if (accumulated >= per) {
            accumulated = 0;
            refillOneFood(player);
        }
        photoSeconds.put(uuid, accumulated);
    }

    /** One food point plus its saturation cap — the feeding step both treant sheets share. */
    private void refillOneFood(Player player) {
        if (player.getFoodLevel() < 20) {
            player.setFoodLevel(player.getFoodLevel() + 1);
            player.setSaturation(Math.min(player.getFoodLevel(), player.getSaturation() + 0.5f));
        }
    }

    /**
     * CURSED TREANT feeding (its sheet): inverted photosynthesis — under
     * open night sky its hunger refills at the treant's own number
     * (+1 per 8s, mirrored exactly; same engine, flipped clock).
     */
    private void handleMoonlight(Player player) {
        UUID uuid = player.getUniqueId();
        boolean underMoon = SubraceLogic.moonlightFeeds(
                player.getWorld().getEnvironment() == org.bukkit.World.Environment.NORMAL,
                WorldState.isNight(player, plugin),
                player.getLocation().getBlock().getLightFromSky());
        if (!underMoon) {
            photoSeconds.put(uuid, 0);
            return;
        }
        int per = Math.max(1, plugin.getConfig().getInt("treant.photosynthesis-seconds-per-food", 8));
        int accumulated = photoSeconds.getOrDefault(uuid, 0) + 2;
        if (SubraceLogic.feedingTickDue(accumulated, per)) {
            accumulated = 0;
            refillOneFood(player);
        }
        photoSeconds.put(uuid, accumulated);
    }

    /** One random block in the presence radius (x/z within radius, y within ±2 of the player). */
    private Block randomBlockNear(Location center, int radius) {
        int dx = random.nextInt(radius * 2 + 1) - radius;
        int dz = random.nextInt(radius * 2 + 1) - radius;
        int dy = random.nextInt(5) - 2;
        return center.clone().add(dx, dy, dz).getBlock();
    }

    /**
     * CURSED TREANT presence (its sheet): Verdant Presence INVERTED into
     * Grave Bloom — fungi, mushrooms and nether wart thrive in its radius;
     * LIVING crops get no bonus. The garden does not thrive around it;
     * it haunts.
     */
    private void handleGraveBloom(Player player) {
        var cfg = plugin.getConfig();
        int radius = cfg.getInt("treant.verdant-radius", 8);
        int perTick = cfg.getInt("treant.verdant-blocks-per-tick", 3);
        Location center = player.getLocation();

        for (int i = 0; i < perTick; i++) {
            Block block = randomBlockNear(center, radius);
            if (SubraceLogic.graveBloomAdvances(block.getType().name())
                    && block.getBlockData() instanceof Ageable ageable) {
                if (ageable.getAge() < ageable.getMaximumAge()) {
                    ageable.setAge(ageable.getAge() + 1);
                    block.setBlockData(ageable, false);
                    if (random.nextDouble() < 0.25) {
                        block.getWorld().spawnParticle(Particle.SOUL,
                                block.getLocation().add(0.5, 0.6, 0.5), 1, 0.2, 0.2, 0.2, 0);
                    }
                }
            } else if (SubraceLogic.graveBloomThrives(block.getType().name())) {
                if (random.nextDouble() < 0.25) {
                    block.getWorld().spawnParticle(Particle.SOUL,
                            block.getLocation().add(0.5, 0.6, 0.5), 1, 0.2, 0.2, 0.2, 0);
                }
            }
            // Any other Ageable is a LIVING crop: no bonus. Deliberately skipped.
        }
    }

    private void handleVerdantPresence(Player player) {
        var cfg = plugin.getConfig();
        int radius = cfg.getInt("treant.verdant-radius", 8);
        int perTick = cfg.getInt("treant.verdant-blocks-per-tick", 3);
        Location center = player.getLocation();

        for (int i = 0; i < perTick; i++) {
            Block block = randomBlockNear(center, radius);
            if (block.getBlockData() instanceof Ageable ageable) {
                if (ageable.getAge() < ageable.getMaximumAge()) {
                    ageable.setAge(ageable.getAge() + 1);
                    block.setBlockData(ageable, false);
                    if (random.nextDouble() < 0.25) {
                        block.getWorld().spawnParticle(Particle.HAPPY_VILLAGER,
                                block.getLocation().add(0.5, 0.6, 0.5), 1, 0.2, 0.2, 0.2, 0);
                    }
                }
            }
        }
    }
}
