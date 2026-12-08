package com.argutus.races;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.type.Bed;
import org.bukkit.event.block.Action;
import org.bukkit.event.world.TimeSkipEvent;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import org.bukkit.projectiles.ProjectileSource;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The event leg: join/quit lifecycle, combat and feeding rules (Door 3
 * accidental turning starts here), hunger drain, XP and sleep/phantom
 * gates, and the death rules. Anything stateful lands in RaceManager;
 * the pure decisions live in SubraceLogic / FactionLogic.
 */
public class RaceListener implements Listener {

    private final ArgutusRaces plugin;
    private final Random random = new Random();
    private final Map<UUID, Long> feedCooldowns = new HashMap<>();

    private static final Set<org.bukkit.entity.EntityType> UNDEAD = Set.of(
            org.bukkit.entity.EntityType.ZOMBIE, org.bukkit.entity.EntityType.ZOMBIE_VILLAGER,
            org.bukkit.entity.EntityType.HUSK, org.bukkit.entity.EntityType.DROWNED,
            org.bukkit.entity.EntityType.SKELETON, org.bukkit.entity.EntityType.STRAY,
            org.bukkit.entity.EntityType.WITHER_SKELETON, org.bukkit.entity.EntityType.PHANTOM,
            org.bukkit.entity.EntityType.ZOMBIFIED_PIGLIN, org.bukkit.entity.EntityType.ZOGLIN,
            org.bukkit.entity.EntityType.SKELETON_HORSE, org.bukkit.entity.EntityType.ZOMBIE_HORSE,
            org.bukkit.entity.EntityType.WITHER);

    private static final Set<Material> ORES = Set.of(
            Material.COAL_ORE, Material.DEEPSLATE_COAL_ORE,
            Material.IRON_ORE, Material.DEEPSLATE_IRON_ORE,
            Material.COPPER_ORE, Material.DEEPSLATE_COPPER_ORE,
            Material.GOLD_ORE, Material.DEEPSLATE_GOLD_ORE, Material.NETHER_GOLD_ORE,
            Material.REDSTONE_ORE, Material.DEEPSLATE_REDSTONE_ORE,
            Material.LAPIS_ORE, Material.DEEPSLATE_LAPIS_ORE,
            Material.DIAMOND_ORE, Material.DEEPSLATE_DIAMOND_ORE,
            Material.EMERALD_ORE, Material.DEEPSLATE_EMERALD_ORE,
            Material.NETHER_QUARTZ_ORE, Material.ANCIENT_DEBRIS);

    public RaceListener(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    private RaceManager manager() {
        return plugin.getRaceManager();
    }

    // ------------------------------------------------------------ lifecycle

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // Load the player's race record FRESH from its per-player file
        // (1.4.5, audit CRIT-1): in the shared directory it may have
        // been written by the other server since this server last
        // saw them — never serve the boot-time copy.
        manager().loadPlayerFresh(player.getUniqueId());
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            manager().applyAttributes(player);
            manager().updateTabPrefix(player);
        }, 1L);
        // A turning whose period ran out while the player was offline lands now.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) manager().completeDueTurnings();
        }, 5L);
        // RELAPSE POLL at login (1.4.1): same Faith stage read the engine tick runs.
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (player.isOnline()) plugin.getEngine().pollRelapse(player);
        }, 6L);
        if (!manager().hasRace(player)) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (player.isOnline() && !manager().hasRace(player)) {
                    if (manager().hasPendingBaseChoice(player.getUniqueId())) {
                        // Subrace migration: the Vampire subrace is already
                        // theirs — only the base race is owed (one-time choice).
                        player.sendMessage(Component.text(
                                "Vampirism is now a SUBRACE, carried over any race. You already carry it — "
                                        + "choose the base race underneath it. This choice is one-time and permanent.",
                                NamedTextColor.DARK_RED));
                    } else {
                        player.sendMessage(Component.text(
                                "Welcome to Argutus Gaming! Choose your race to begin. (/race menu)",
                                NamedTextColor.GOLD));
                    }
                    plugin.getMenuManager().openPickMenu(player);
                }
            }, 25L);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> manager().applyAttributes(player), 1L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        manager().handleQuit(event.getPlayer());
        plugin.getSpellManager().clearPlayerState(event.getPlayer().getUniqueId());
        feedCooldowns.remove(event.getPlayer().getUniqueId());
        managedSleeps.remove(event.getPlayer().getUniqueId());
    }

    // ----------------------------------------------------------------- chat

    @EventHandler
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        if (!manager().hasRace(player) && manager().getSubrace(player.getUniqueId()) == null) return;
        String display = manager().displayNameOf(player.getUniqueId());
        NamedTextColor color = manager().colorOf(player.getUniqueId());
        event.renderer((source, sourceDisplayName, message, viewer) ->
                Component.text("[" + display + "] ", color)
                        .append(Component.text("<", NamedTextColor.GRAY))
                        .append(sourceDisplayName)
                        .append(Component.text("> ", NamedTextColor.GRAY))
                        .append(message));
    }

    // ------------------------------------------------------------------- xp

    @EventHandler(ignoreCancelled = true)
    public void onExp(PlayerExpChangeEvent event) {
        Race race = manager().getRace(event.getPlayer());
        if (race == null) return;
        double mult = switch (race) {
            case HUMAN -> plugin.getConfig().getDouble("xp.human-multiplier", 1.25);
            case ORC -> plugin.getConfig().getDouble("xp.orc-multiplier", 0.75);
            default -> 1.0;
        };
        if (mult != 1.0) {
            event.setAmount((int) Math.round(event.getAmount() * mult));
        }
    }

    // --------------------------------------------------------------- hunger

    @EventHandler(ignoreCancelled = true)
    public void onFoodLevel(FoodLevelChangeEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        Race race = manager().getRace(player);
        if (race == null) return;

        int oldLevel = player.getFoodLevel();
        int newLevel = event.getFoodLevel();

        if (newLevel < oldLevel) {
            double mult = drainMultiplier(player, race);
            if (mult == 1.0) return;
            event.setCancelled(true);
            double debt = manager().addDrainDebt(player.getUniqueId(), (oldLevel - newLevel) * mult);
            int whole = (int) Math.floor(debt + 1e-9);
            if (whole > 0) {
                player.setFoodLevel(Math.max(0, oldLevel - whole));
                manager().setDrainDebt(player.getUniqueId(), debt - whole);
            }
        } else if (newLevel > oldLevel && manager().isWerewolf(player)) {
            // WEREWOLF DIET (1.4.23): meat restores full hunger; non-meat
            // restores the configured fraction (the vampire's normal-food
            // rule, mirrored) — decided by WerewolfLogic on the item eaten.
            if (event.getItem() != null) {
                int gain = newLevel - oldLevel;
                double eff = WerewolfLogic.foodEffectiveness(event.getItem().getType().name(),
                        plugin.getConfig().getDouble("werewolf.food-nonmeat-effectiveness", 0.5));
                if (eff < 1.0) {
                    event.setFoodLevel(oldLevel + (int) Math.round(gain * eff));
                }
            }
        } else if (newLevel > oldLevel && (manager().isVampire(player) || manager().relapseFeeding(player.getUniqueId()))) {
            if (manager().isCursedTreant(player.getUniqueId())) {
                // CURSED TREANT sheet: food is NOTHING — it isn't an animal
                // anymore. Only eating is zeroed; blood (the bite sets the
                // bar directly, no item) and moonlight still feed it.
                if (event.getItem() != null) {
                    event.setFoodLevel(oldLevel);
                }
                return;
            }
            int gain = newLevel - oldLevel;
            double eff = plugin.getConfig().getDouble("vampire.food-effectiveness", 0.5);
            event.setFoodLevel(oldLevel + (int) Math.round(gain * eff));
        }
    }

    private double drainMultiplier(Player player, Race race) {
        var cfg = plugin.getConfig();
        // CURSED TREANT: the treant's light-dependent penalty moved to the
        // DAY (its sheet) — under the moon it never drains (and the engine
        // refills it); at night away from the sky the vampire night rule
        // holds; in daylight it starves at the treant's dark rate.
        if (manager().isCursedTreant(player.getUniqueId())) {
            if (player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER) return 0.0;
            if (WorldState.isNight(player, plugin)) return 0.0;
            return cfg.getDouble("hunger.treant-dark-drain-multiplier", 2.0);
        }
        // WEREWOLF (1.4.23): hunger drains FASTER at night — the
        // configured extra fraction over the plain rate (default +50%).
        // The Nether reads as night for the whole moon package, drain
        // included (WerewolfLogic.nightDrainMultiplier decides).
        if (manager().isWerewolf(player)) {
            boolean nether = player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER;
            boolean night = nether || WorldState.isNight(player, plugin);
            // HOMELAND (1.4.23): in a werewolf homeland the PENALTY is
            // scaled by the homeland factor (halved at full strength) —
            // the vampire sunlight-at-home relief, mirrored.
            double homeland = night ? manager().werewolfHomelandPenaltyFactor(player) : 1.0;
            double mult = WerewolfLogic.nightDrainMultiplier(night,
                    cfg.getDouble("werewolf.night-hunger-drain-extra-fraction", 0.5), homeland);
            if (!night) {
                // By day the base race's own drain table still applies.
                return switch (race) {
                    case HUMAN -> cfg.getDouble("hunger.human-drain-multiplier", 0.8);
                    case ORC -> cfg.getDouble("hunger.orc-drain-multiplier", 1.3);
                    case DWARF -> WorldState.inSurfaceDaylight(player)
                            ? cfg.getDouble("hunger.dwarf-surface-drain-multiplier", 1.25) : 1.0;
                    case TREANT -> WorldState.inDirectSunlight(player)
                            ? 0.0 : cfg.getDouble("hunger.treant-dark-drain-multiplier", 2.0);
                    default -> 1.0;
                };
            }
            return mult;
        }
        // Any vampire (subrace or legacy base): no drain at night, and none
        // in the Nether (the night package reads always-on there).
        if (manager().isVampire(player) || manager().relapseNightPackage(player.getUniqueId())) {
            if (player.getWorld().getEnvironment() == org.bukkit.World.Environment.NETHER) return 0.0;
            return WorldState.isNight(player, plugin) ? 0.0 : 1.0;
        }
        return switch (race) {
            case HUMAN -> cfg.getDouble("hunger.human-drain-multiplier", 0.8);
            case ORC -> cfg.getDouble("hunger.orc-drain-multiplier", 1.3);
            case DWARF -> WorldState.inSurfaceDaylight(player)
                    ? cfg.getDouble("hunger.dwarf-surface-drain-multiplier", 1.25) : 1.0;
            case TREANT -> WorldState.inDirectSunlight(player)
                    ? 0.0 : cfg.getDouble("hunger.treant-dark-drain-multiplier", 2.0);
            default -> 1.0;
        };
    }

    // ---------------------------------------------------------------- sleep

    /**
     * Plugin-managed sleepers (1.4.18): players THIS plugin put into a
     * bed vanilla would have refused — a vampire's day bed, a Nether
     * bed — mapped to the decision that put them there. The TimeSkip
     * handler reads this to know whose completed sleep a skip belongs
     * to; bed-leave and quit clear it. SleepLogic holds the law; this
     * section is only the event glue.
     */
    private final Map<UUID, SleepLogic.Decision> managedSleeps = new HashMap<>();

    /** The night refusal, in the world's voice (1.4.18). */
    private static final String VAMPIRE_NIGHT_REFUSAL =
            "The night is yours — a vampire's rest comes only with the sun.";
    /** The pre-1.4.18 blanket ban, kept for the vampire-day-sleep=off state. */
    private static final String VAMPIRE_NO_SLEEP = "Vampires do not sleep.";
    /** A forced entry the platform still refused (dead, already sleeping, broken bed). */
    private static final String BED_REJECTS = "The bed rejects you.";

    private boolean vampireForSleep(Player player) {
        // The sleep axis belongs to the subrace (conflict table): ANY
        // vampire, whatever their base race. Stage 3 THE SHADOW
        // re-attaches this axis in relapse — under the 1.4.18 law the
        // axis reads as the day-only window, not the old total ban, so
        // phantom eligibility (insomnia) follows the same window.
        return manager().isVampire(player) || manager().relapseSleepPhantom(player.getUniqueId());
    }

    /** The server's overworld: the first NORMAL world, or null if there is none. */
    private World overworld() {
        for (World world : Bukkit.getWorlds()) {
            if (world.getEnvironment() == World.Environment.NORMAL) return world;
        }
        return null;
    }

    /**
     * Day or night, ALWAYS off the overworld clock (Tyler's approved
     * default): a vampire's Nether bed is gated by the sun they cannot
     * see. Falls back to the player's own world only on a server with
     * no overworld at all.
     */
    private boolean overworldDay(Player player) {
        World world = overworld();
        if (world == null) world = player.getWorld();
        return SleepLogic.isDay(world.getTime(),
                plugin.getConfig().getLong("vampire.night-start", 13000L),
                plugin.getConfig().getLong("vampire.night-end", 23000L));
    }

    /** The configured Nether-sleep base races; an absent key means the approved defaults. */
    private Set<Race> netherSleepRaces() {
        var cfg = plugin.getConfig();
        if (!cfg.contains("sleep.nether-sleep-races")) {
            return EnumSet.of(Race.DEMON, Race.TIEFLING);
        }
        Set<Race> out = EnumSet.noneOf(Race.class);
        for (String name : cfg.getStringList("sleep.nether-sleep-races")) {
            Race race = Race.fromName(name);
            if (race != null) out.add(race);
        }
        return out;
    }

    private static SleepLogic.Env envOf(World world) {
        return switch (world.getEnvironment()) {
            case NORMAL -> SleepLogic.Env.NORMAL;
            case NETHER -> SleepLogic.Env.NETHER;
            case THE_END -> SleepLogic.Env.THE_END;
            default -> SleepLogic.Env.OTHER;
        };
    }

    /** The one bed decision every sleep handler reads. */
    private SleepLogic.Decision bedDecision(Player player, World world) {
        var cfg = plugin.getConfig();
        // WEREWOLF FULL-MOON LAW (1.4.23): sleep is refused on the
        // forced nights only — read off the bed's own world clock (the
        // moon lives in that world's sky; Nether/End have none).
        boolean werewolfFullMoon = manager().isWerewolf(player) && WerewolfLogic.sleepRefused(true,
                WerewolfLogic.skyOf(world.getEnvironment().name()), world.getFullTime(),
                cfg.getLong("vampire.night-start", 13000L),
                cfg.getLong("vampire.night-end", 23000L));
        return SleepLogic.decideBed(
                cfg.getBoolean("sleep.nether-beds", true),
                cfg.getBoolean("sleep.vampire-day-sleep", true),
                vampireForSleep(player),
                manager().getRace(player),
                netherSleepRaces(),
                envOf(world),
                overworldDay(player),
                werewolfFullMoon);
    }

    private void refuseWerewolfFullMoon(Player player) {
        player.sendActionBar(Component.text(
                "The full moon holds you — there is no sleep for the wolf tonight.",
                NamedTextColor.GOLD));
    }

    private void refuseVampire(Player player) {
        boolean window = plugin.getConfig().getBoolean("sleep.vampire-day-sleep", true);
        player.sendActionBar(Component.text(window ? VAMPIRE_NIGHT_REFUSAL : VAMPIRE_NO_SLEEP,
                NamedTextColor.DARK_RED));
    }

    /** The head half of a bed (vanilla sleeps at the head; a click may land on the foot). */
    private Block bedHead(Block block) {
        if (block.getBlockData() instanceof Bed bed && bed.getPart() == Bed.Part.FOOT) {
            return block.getRelative(bed.getFacing());
        }
        return block;
    }

    /**
     * Put a player into a bed vanilla refused, via HumanEntity.sleep
     * with force — the platform call that discards vanilla's day /
     * dimension / distance verdicts (bytecode-verified on Paper
     * 1.21.1; see SPEC 1.4.18). A successful entry also sets the
     * respawn point at the bed: rest in the Nether means waking there
     * (vanilla's own bed flow sets it too, on the same click path).
     * If the platform still refuses, the player is told — never left
     * in a stuck or silent state.
     */
    private void forceSleep(Player player, Block bedBlock, SleepLogic.Decision kind) {
        if (player.isSleeping() || player.isDead()) return;
        Block head = bedHead(bedBlock);
        if (player.sleep(head.getLocation(), true)) {
            player.setRespawnLocation(head.getLocation(), true);
            managedSleeps.put(player.getUniqueId(), kind);
        } else {
            player.sendActionBar(Component.text(BED_REJECTS, NamedTextColor.DARK_RED));
        }
    }

    /**
     * The front door for every forced sleep: a right-click on a bed.
     * Cancelling the interact is what stops the Nether explosion (the
     * blast is the bed's use outcome; a denied use never happens) and
     * what keeps vanilla's "you can sleep only at night" off a
     * vampire's day bed. Runs at HIGHEST with ignoreCancelled, so a
     * protection plugin's earlier denial is honoured, never overridden.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBedInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (event.getHand() != EquipmentSlot.HAND) return;
        Block clicked = event.getClickedBlock();
        if (clicked == null || !(clicked.getBlockData() instanceof Bed)) return;
        Player player = event.getPlayer();
        SleepLogic.Decision decision = bedDecision(player, clicked.getWorld());
        switch (decision) {
            case FORCE_VAMPIRE_DAY_SLEEP, FORCE_NETHER_REST -> {
                event.setCancelled(true);
                forceSleep(player, clicked, decision);
            }
            case REFUSE_VAMPIRE -> {
                // Only the Nether needs the interact itself stopped:
                // there the refusal must also prevent the explosion.
                // The bed rejects the vampire by the hour, not the
                // dimension. (In the overworld the bed-enter event
                // below delivers the same refusal.)
                if (clicked.getWorld().getEnvironment() == World.Environment.NETHER) {
                    event.setCancelled(true);
                    refuseVampire(player);
                }
            }
            case REFUSE_WEREWOLF_FULL_MOON -> refuseWerewolfFullMoon(player);
            default -> {
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent event) {
        Player player = event.getPlayer();
        SleepLogic.Decision decision = bedDecision(player, event.getBed().getWorld());
        switch (decision) {
            case REFUSE_VAMPIRE -> {
                event.setCancelled(true);
                refuseVampire(player);
            }
            case REFUSE_WEREWOLF_FULL_MOON -> {
                event.setCancelled(true);
                refuseWerewolfFullMoon(player);
            }
            case FORCE_VAMPIRE_DAY_SLEEP, FORCE_NETHER_REST -> {
                // Backstop: the interact door normally forces entry
                // itself. If a bed attempt still reached vanilla and
                // was refused (an off-hand click, another plugin's
                // doing), force it next tick — the forced entry
                // re-fires this event with result OK and falls through.
                PlayerBedEnterEvent.BedEnterResult result = event.getBedEnterResult();
                if (result == PlayerBedEnterEvent.BedEnterResult.NOT_POSSIBLE_NOW
                        || result == PlayerBedEnterEvent.BedEnterResult.NOT_POSSIBLE_HERE) {
                    Block bed = event.getBed();
                    Bukkit.getScheduler().runTask(plugin, () -> {
                        if (player.isOnline()) forceSleep(player, bed, decision);
                    });
                }
            }
            default -> {
            }
        }
    }

    @EventHandler
    public void onBedLeave(PlayerBedLeaveEvent event) {
        managedSleeps.remove(event.getPlayer().getUniqueId());
    }

    /**
     * The dusk wake (1.4.18). Vanilla's own sleep machinery decides
     * WHEN a sleep completes — its players-sleeping-percentage rule
     * over the sleeping world's own population, its 100-tick deep
     * sleep, both verified against the platform (SPEC 1.4.18) — and
     * fires this event at that moment. All this handler decides is
     * WHERE a completed sleep lands when the sleepers are ours:
     * an overworld skip caused by a vampire's day-sleep is re-aimed
     * from dawn to dusk; a Nether skip caused by managed sleepers is
     * cancelled (the Nether has no cycle to skip, and a rest must not
     * end at 100 ticks) — except that a vampire's completed Nether
     * day-sleep still advances the OVERWORLD to dusk and wakes them.
     */
    @EventHandler(ignoreCancelled = true)
    public void onTimeSkip(TimeSkipEvent event) {
        if (event.getSkipReason() != org.bukkit.event.world.ClockTimeSkipEvent.SkipReason.NIGHT_SKIP) return;
        World world = skipWorld(event);
        if (world == null) return;
        boolean vampireDeep = managedDeepSleeper(world, SleepLogic.Decision.FORCE_VAMPIRE_DAY_SLEEP);
        boolean restDeep = managedDeepSleeper(world, SleepLogic.Decision.FORCE_NETHER_REST);
        World over = overworld();
        boolean owDay = over != null && SleepLogic.isDay(over.getTime(),
                plugin.getConfig().getLong("vampire.night-start", 13000L),
                plugin.getConfig().getLong("vampire.night-end", 23000L));
        long duskTime = plugin.getConfig().getLong("sleep.dusk-time", 13000L);
        switch (SleepLogic.decideSkip(true, envOf(world), vampireDeep, restDeep, owDay)) {
            case REDIRECT_TO_DUSK -> event.setSkipAmount(SleepLogic.duskSkipAmount(world.getFullTime(), duskTime));
            case CANCEL_ONLY -> event.setCancelled(true);
            case CANCEL_AND_ADVANCE_DUSK -> {
                event.setCancelled(true);
                if (over != null && Boolean.TRUE.equals(over.getGameRuleValue(GameRule.DO_DAYLIGHT_CYCLE))) {
                    over.setFullTime(SleepLogic.duskTarget(over.getFullTime(), duskTime));
                }
                wakeManagedSleepers(world);
            }
            default -> {
            }
        }
    }

    /**
     * Paper 26.3's TimeSkipEvent names a world CLOCK, not a world:
     * resolve it against the worlds' default clocks. On a tie
     * (worlds sharing a clock), prefer a world holding a managed
     * sleeper, then the overworld — the decisions are sleeper-driven
     * either way.
     */
    private World skipWorld(TimeSkipEvent event) {
        World first = null;
        World normal = null;
        for (World world : Bukkit.getWorlds()) {
            if (!world.getDefaultClock().equals(event.getClock())) continue;
            if (first == null) first = world;
            if (world.getEnvironment() == World.Environment.NORMAL && normal == null) normal = world;
            for (UUID id : managedSleeps.keySet()) {
                Player sleeper = Bukkit.getPlayer(id);
                if (sleeper != null && sleeper.getWorld().equals(world) && sleeper.isSleeping()) return world;
            }
        }
        return normal != null ? normal : first;
    }

    /** A managed sleeper of the given kind, in this world, past vanilla's deep-sleep threshold. */
    private boolean managedDeepSleeper(World world, SleepLogic.Decision kind) {
        for (Map.Entry<UUID, SleepLogic.Decision> entry : managedSleeps.entrySet()) {
            if (entry.getValue() != kind) continue;
            Player sleeper = Bukkit.getPlayer(entry.getKey());
            if (sleeper != null && sleeper.getWorld().equals(world)
                    && sleeper.isSleeping() && sleeper.getSleepTicks() >= SleepLogic.DEEP_SLEEP_TICKS) {
                return true;
            }
        }
        return false;
    }

    /** Wake every managed sleeper in a world (a cancelled skip leaves vanilla's wake-up undone). */
    private void wakeManagedSleepers(World world) {
        for (UUID id : new java.util.ArrayList<>(managedSleeps.keySet())) {
            Player sleeper = Bukkit.getPlayer(id);
            if (sleeper != null && sleeper.getWorld().equals(world) && sleeper.isSleeping()) {
                sleeper.wakeup(false);
            }
        }
    }

    // ------------------------------------------------------------- targeting

    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetLivingEntityEvent event) {
        if (!(event.getTarget() instanceof Player player)) return;
        Entity entity = event.getEntity();

        // A thrall never targets its owner, nor any member of its owner's
        // faction (Tyler, 2026-11-28). Faction membership is read live at
        // event time, so a mid-summon faction change is honoured.
        UUID thrallOwner = plugin.getSpellManager().getThrallOwner(entity);
        if (thrallOwner != null) {
            if (thrallProtected(thrallOwner, player)) {
                event.setCancelled(true);
                event.setTarget(null);
            }
            return;
        }

        if (!(entity instanceof Mob mob)) return;
        Race race = manager().getRace(player);
        if (manager().isVampire(player)) {
            // Undead trait: hostile mobs leave vampires alone unless provoked.
            if (!manager().wasProvokedBy(mob.getUniqueId(), player.getUniqueId())) {
                event.setCancelled(true);
                event.setTarget(null);
            }
        } else if (race == Race.HALFLING) {
            double range = plugin.getConfig().getDouble("halfling.detection-range", 10.0);
            if (mob.getLocation().distanceSquared(player.getLocation()) > range * range) {
                event.setCancelled(true);
                event.setTarget(null);
            }
        }
    }

    // --------------------------------------------------------------- damage

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        // Thrall friendly-fire backstop: targeting rules keep a thrall off
        // its owner and his faction, but projectiles and splash already in
        // flight bypass targeting — cancel thrall-sourced damage to them.
        if (event instanceof EntityDamageByEntityEvent thrallHit
                && event.getEntity() instanceof Player hurt) {
            Entity source = thrallSource(thrallHit.getDamager());
            if (source != null) {
                UUID owner = plugin.getSpellManager().getThrallOwner(source);
                if (owner != null && thrallProtected(owner, hurt)) {
                    event.setCancelled(true);
                    return;
                }
            }
        }

        var cfg = plugin.getConfig();
        EntityDamageEvent.DamageCause cause = event.getCause();

        // ---- victim-side racial modifiers
        if (event.getEntity() instanceof Player victim) {
            Race vRace = manager().getRace(victim);
            if (vRace != null) {
                switch (cause) {
                    case FALL -> {
                        if (vRace == Race.ELF) {
                            event.setDamage(event.getDamage() * cfg.getDouble("damage.elf-fall-multiplier", 0.5));
                        } else if (vRace == Race.HALFLING) {
                            event.setDamage(event.getDamage() * cfg.getDouble("damage.halfling-fall-multiplier", 0.25));
                        }
                    }
                    case FIRE, FIRE_TICK, LAVA, HOT_FLOOR -> {
                        if (vRace == Race.TIEFLING) {
                            event.setDamage(event.getDamage() * cfg.getDouble("damage.tiefling-fire-multiplier", 0.5));
                        } else if (vRace == Race.TREANT) {
                            event.setDamage(event.getDamage() * cfg.getDouble("damage.treant-fire-multiplier", 1.5));
                            if (cause == EntityDamageEvent.DamageCause.FIRE || cause == EntityDamageEvent.DamageCause.LAVA) {
                                victim.setFireTicks(victim.getFireTicks()
                                        + cfg.getInt("damage.treant-extra-burn-ticks", 40));
                            }
                        }
                    }
                    case FREEZE -> {
                        if (vRace == Race.TIEFLING) {
                            event.setDamage(event.getDamage() * cfg.getDouble("tiefling.freeze-damage-multiplier", 2.0));
                        }
                    }
                    default -> {
                    }
                }
                // Treant axe vulnerability
                if (vRace == Race.TREANT && event instanceof EntityDamageByEntityEvent byEntity
                        && byEntity.getDamager() instanceof Player attacker
                        && attacker.getInventory().getItemInMainHand().getType().name().endsWith("_AXE")) {
                    event.setDamage(event.getDamage() * cfg.getDouble("damage.treant-axe-multiplier", 1.25));
                }
            }
        }

        if (!(event instanceof EntityDamageByEntityEvent byEntity)) return;

        // ---- attacker-side racial modifiers
        Player attacker = resolveAttacker(byEntity);
        if (attacker == null) return;
        Race aRace = manager().getRace(attacker);
        if (aRace == null) return;

        boolean melee = cause == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || cause == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK;
        boolean projectile = cause == EntityDamageEvent.DamageCause.PROJECTILE;

        // Provocation: a mob a vampire attacks may fight back.
        if (manager().isVampire(attacker) && byEntity.getEntity() instanceof LivingEntity living
                && !(living instanceof Player)) {
            long expiry = System.currentTimeMillis()
                    + cfg.getLong("vampire.provoked-memory-seconds", 30L) * 1000L;
            manager().markProvoked(living.getUniqueId(), attacker.getUniqueId(), expiry);
        }

        if (projectile && byEntity.getDamager() instanceof Projectile proj) {
            if (aRace == Race.ELF) {
                event.setDamage(event.getDamage() * cfg.getDouble("damage.elf-arrow-multiplier", 1.2));
            } else if (aRace == Race.ORC) {
                event.setDamage(event.getDamage() * cfg.getDouble("damage.orc-bow-multiplier", 0.8));
            }
            if (aRace == Race.MERFOLK && proj instanceof Trident) {
                event.setDamage(event.getDamage() * merfolkTridentMultiplier(attacker));
            }
        }

        if (melee) {
            // WEREWOLF ACCIDENTAL SPREAD (1.4.23): a werewolf IN WOLF
            // FORM landing a melee hit on a player accrues infection
            // risk — the Door-3 shape under the werewolf namespace.
            if (event.getEntity() instanceof Player wolfVictim) {
                maybeWerewolfInfection(attacker, wolfVictim, true);
            }
            // Lifesteal belongs to the vampire package (feeding axis): any
            // vampire, whatever the host race. Applied on final damage.
            if (manager().isVampire(attacker) || manager().relapseFeeding(attacker.getUniqueId())) {
                double heal = event.getFinalDamage() * cfg.getDouble("vampire.lifesteal-fraction", 0.20);
                if (heal > 0) {
                    var max = attacker.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
                    double maxHealth = max != null ? max.getValue() : 20.0;
                    attacker.setHealth(Math.min(maxHealth, attacker.getHealth() + heal));
                }
            }
            switch (aRace) {
                case ORC -> event.setDamage(event.getDamage() * cfg.getDouble("damage.orc-melee-multiplier", 1.15));
                case HALFLING -> event.setDamage(event.getDamage() * cfg.getDouble("damage.halfling-melee-multiplier", 0.85));
                case MERFOLK -> {
                    if (attacker.getInventory().getItemInMainHand().getType() == Material.TRIDENT) {
                        event.setDamage(event.getDamage() * merfolkTridentMultiplier(attacker));
                    }
                }
                case DEMON -> {
                    if (byEntity.getEntity() instanceof LivingEntity living) {
                        living.setFireTicks(Math.max(living.getFireTicks(), cfg.getInt("demon.ignite-ticks", 60)));
                    }
                }
                case AARAKOCRA -> plugin.getSpellManager().tryDiveBombHit(attacker, byEntity);
                default -> {
                }
            }
            // Halfling Vanish breaks on attack.
            if (aRace == Race.HALFLING) {
                plugin.getSpellManager().breakVanishIfActive(attacker);
            }
        }

        // ---- Tiefling Hellish Rebuke (victim side, attacker is a creature)
        if (event.getEntity() instanceof Player victim && manager().getRace(victim) == Race.TIEFLING
                && byEntity.getDamager() instanceof LivingEntity damager) {
            if (random.nextDouble() < cfg.getDouble("tiefling.rebuke-chance", 0.20)) {
                damager.setFireTicks(Math.max(damager.getFireTicks(), cfg.getInt("tiefling.rebuke-fire-ticks", 60)));
            }
        }
    }

    private double merfolkTridentMultiplier(Player merfolk) {
        if (!merfolk.isInWater()) return 1.0;
        return WorldState.isOceanBiome(merfolk)
                ? plugin.getConfig().getDouble("damage.merfolk-trident-ocean-multiplier", 1.25)
                : plugin.getConfig().getDouble("damage.merfolk-trident-fresh-multiplier", 1.10);
    }

    private Player resolveAttacker(EntityDamageByEntityEvent event) {
        Entity damager = event.getDamager();
        if (damager instanceof Player player) return player;
        if (damager instanceof Projectile projectile) {
            ProjectileSource shooter = projectile.getShooter();
            if (shooter instanceof Player player) return player;
        }
        return null;
    }

    // --------------------------------------------------------------- feeding

    @EventHandler(ignoreCancelled = true)
    public void onFeed(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        // Feeding is the subrace's axis: any vampire drinks, any host race.
        // Stage 2 THE THIRST (1.4.1): feeding returns in relapse, before the subrace does.
        if (!manager().isVampire(player) && !manager().relapseFeeding(player.getUniqueId())) return;
        if (player.isSneaking()) return; // sneak + right-click is spell casting
        if (player.getGameMode() == GameMode.CREATIVE || player.getGameMode() == GameMode.SPECTATOR) return;
        if (player.getInventory().getItemInMainHand().getType() != Material.AIR) return;
        if (!(event.getRightClicked() instanceof LivingEntity target)) return;
        if (target instanceof ArmorStand) return;
        if (target.getUniqueId().equals(player.getUniqueId())) return;

        var cfg = plugin.getConfig();
        long cooldownMillis = cfg.getLong("vampire.feed.cooldown-seconds", 2L) * 1000L;
        long now = System.currentTimeMillis();
        Long last = feedCooldowns.get(player.getUniqueId());
        if (last != null && now - last < cooldownMillis) return;

        // THE DEEP DRINK (1.4.17 avenue 9): drinking from a CARRIER
        // vampire — one who holds the bat and is NOT your sire — is a
        // different act from feeding, tried before the undead refusal
        // and only on the full eligibility read (avenue on, drinker
        // bat-less, target a holding carrier, not the sire, no debt
        // outstanding). Success wakes the bat in the drinker; failure
        // lays a BLOOD DEBT: weakness and hunger now, and no deep
        // drink again until the debt horizon clears.
        if (target instanceof Player deepTarget && manager().isVampire(player)
                && manager().deepDrinkDecisionFor(player.getUniqueId(), deepTarget.getUniqueId())
                        == AvenueLogic.DeepDrinkDecision.ELIGIBLE) {
            feedCooldowns.put(player.getUniqueId(), now);
            boolean success = manager().deepDrinkRolls();
            manager().applyDeepDrink(player.getUniqueId(), success);
            player.getWorld().playSound(target.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 0.5f);
            if (success) {
                player.sendMessage(Component.text("You drink deep of a carrier's blood — and something "
                        + "with wings stirs in yours. The bat is yours now. (/morph)", NamedTextColor.DARK_RED));
                deepTarget.sendActionBar(Component.text(
                        "A vampire drinks deep of your blood.", NamedTextColor.DARK_RED));
                plugin.getAnnalsHook().record("MORPH_DEEP_DRINK",
                        player.getName() + " took the bat by the Deep Drink from " + deepTarget.getName() + ".");
            } else {
                player.addPotionEffect(new org.bukkit.potion.PotionEffect(
                        org.bukkit.potion.PotionEffectType.WEAKNESS, 20 * 60, 1, false, true));
                player.addPotionEffect(new org.bukkit.potion.PotionEffect(
                        org.bukkit.potion.PotionEffectType.HUNGER, 20 * 30, 0, false, true));
                player.setFoodLevel(Math.max(0, player.getFoodLevel() - 4));
                player.sendMessage(Component.text("The blood rejects you. A debt settles in your veins — "
                        + "weakness now, and no deep drink again until it clears.", NamedTextColor.DARK_RED));
                plugin.getAnnalsHook().record("MORPH_DEEP_DRINK_FAILED",
                        player.getName() + " failed the Deep Drink and took a blood debt.");
            }
            return;
        }

        // Undead give nothing - including vampire players and the vampire's thrall.
        if (target instanceof Player targetPlayer && manager().isVampire(targetPlayer)) {
            player.sendActionBar(Component.text("You cannot drink from the undead.", NamedTextColor.GRAY));
            return;
        }
        if (UNDEAD.contains(target.getType())) {
            player.sendActionBar(Component.text("There is no blood worth drinking here.", NamedTextColor.GRAY));
            return;
        }
        if (plugin.getSpellManager().isThrall(target)) {
            player.sendActionBar(Component.text("Your thrall is not a meal.", NamedTextColor.GRAY));
            return;
        }

        if (player.getFoodLevel() >= 20) {
            feedCooldowns.put(player.getUniqueId(), now);
            player.sendActionBar(Component.text("You are full - the sip is wasted.", NamedTextColor.GRAY));
            return;
        }

        int gain;
        float satGain;
        if (target instanceof Player victim) {
            int want = cfg.getInt("vampire.feed.player-hunger", 2);
            int drained = Math.min(want, victim.getFoodLevel());
            if (drained <= 0) {
                player.sendActionBar(Component.text("There is nothing left to take.", NamedTextColor.GRAY));
                return;
            }
            victim.setFoodLevel(victim.getFoodLevel() - drained);
            gain = drained;
            satGain = (float) cfg.getDouble("vampire.feed.player-saturation", 2.0);
            victim.sendActionBar(Component.text("Fangs at your neck - a vampire is feeding on you!",
                    NamedTextColor.DARK_RED));
            victim.playSound(victim.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 0.6f);
        } else {
            gain = cfg.getInt("vampire.feed.mob-hunger", 2);
            satGain = (float) cfg.getDouble("vampire.feed.mob-saturation", 2.0);
        }

        // DOOR 3 — ACCIDENTAL TRANSMISSION: this feeding may turn the
        // victim. Rolled BEFORE the exposure is recorded (prior count is
        // the accumulation input); the feeding itself is recorded either
        // way — blessed or not, turned or not, it was suffered.
        // A relapsing (not yet restored) feeder cannot transmit: Door 3
        // belongs to full vampires only.
        if (manager().isVampire(player)) maybeAccidentalTurning(player, target);

        feedCooldowns.put(player.getUniqueId(), now);
        player.setFoodLevel(Math.min(20, player.getFoodLevel() + gain));
        player.setSaturation(Math.min(player.getFoodLevel(), player.getSaturation() + satGain));
        // BLOOD-WARD: for a Blood Demon, every drink is also its key to water.
        if (manager().isBloodDemon(player.getUniqueId())) {
            boolean wasWarded = manager().isWarded(player.getUniqueId());
            manager().grantWard(player.getUniqueId());
            if (!wasWarded) {
                player.sendActionBar(Component.text(
                        "The blood-ward takes hold — water is safe, for a while.", NamedTextColor.DARK_PURPLE));
            }
        }
        player.getWorld().playSound(target.getLocation(), Sound.ENTITY_GENERIC_DRINK, 1.0f, 0.8f);
        player.getWorld().spawnParticle(Particle.DUST,
                target.getLocation().add(0, 1.4, 0), 12, 0.25, 0.3, 0.25, 0,
                new Particle.DustOptions(org.bukkit.Color.RED, 1.2f));
        player.sendActionBar(Component.text("You drink deeply. (+" + gain + " hunger)", NamedTextColor.DARK_RED));

        // Enderman blood is unstable: a successful drink blinks the vampire.
        if (target.getType() == org.bukkit.entity.EntityType.ENDERMAN) {
            endermanBlink(player);
        }
    }

    /**
     * DOOR 3 (SPEC, Tyler 2026-11-27 21:13/21:14): after a successful drink
     * from a PLAYER or CITIZEN victim, roll the accident. Players are fully
     * exposed exactly as citizens — same chance, same accumulation, same
     * survival rule, same staged onset, same ACCIDENTAL marker; there is no
     * player-protection branch. Consent is never consulted (it governs
     * Door 2 only). The FEEDER IS NEVER NOTIFIED: they may never know.
     * A live Faith blessing (FaithHook seam, Faith-owned state) makes the
     * chance 0. Plain mobs carry no race record and cannot turn.
     */
    private void maybeAccidentalTurning(Player feeder, LivingEntity target) {
        var cfg = plugin.getConfig();
        RaceManager manager = manager();
        long now = System.currentTimeMillis();
        if (target instanceof Player victim) {
            if (manager.isVampire(victim) || manager.onsetOf(victim.getUniqueId()) != null) {
                manager.recordExposure(victim.getUniqueId(), now);
                return;
            }
            int prior = manager.exposureCount(victim.getUniqueId());
            // FAIL-CLOSED (1.4.6, audit HIGH-1): an UNREADABLE blessing
            // seam blocks the turn exactly as a live blessing does.
            boolean blessed = plugin.getFaithHook().blessingBlocksTurning(victim.getUniqueId());
            boolean survived = SubraceLogic.victimSurvives(victim.isDead(), victim.getHealth());
            boolean turns = SubraceLogic.accidentalTurnOccurs(random.nextDouble(),
                    cfg.getDouble("subrace.accidental-chance", 0.02), prior,
                    cfg.getDouble("subrace.accidental-accumulation-step", 0.5),
                    blessed, false, survived);
            manager.recordExposure(victim.getUniqueId(), now);
            if (turns && manager.beginOnset(victim.getUniqueId(), feeder.getUniqueId())) {
                // The victim feels the sickness take root; the feeder hears nothing.
                victim.sendMessage(Component.text(
                        "A cold wrongness settles under your skin where the fangs were. "
                                + "Something has taken root. (/race status)", NamedTextColor.DARK_RED));
                plugin.getAnnalsHook().record("ACCIDENTAL_TURNING_ONSET",
                        "An accidental infection took root in " + victim.getName()
                                + " at a feeding (sire recorded, ACCIDENTAL).");
            }
            return;
        }
        // Citizen victim (ArgutusNpcs entity): same law, NPCs-record identity.
        UUID citizenId = plugin.getNpcsHook().citizenIdOf(target);
        if (citizenId == null) return;
        var citizen = plugin.getNpcsHook().citizen(citizenId);
        if (citizen == null || !citizen.alive() || !citizen.isCitizen()) return;
        if (citizen.alreadyVampire() || manager.citizenOnsetOf(citizenId) != null) {
            manager.recordCitizenExposure(citizenId, now);
            return;
        }
        int prior = manager.citizenExposureCount(citizenId);
        // FAIL-CLOSED (1.4.6, audit HIGH-1): same gate law as players.
        boolean blessed = plugin.getFaithHook().blessingBlocksTurning(citizenId);
        boolean survived = SubraceLogic.victimSurvives(target.isDead(), target.getHealth());
        boolean turns = SubraceLogic.accidentalTurnOccurs(random.nextDouble(),
                cfg.getDouble("subrace.accidental-chance", 0.02), prior,
                cfg.getDouble("subrace.accidental-accumulation-step", 0.5),
                blessed, false, survived);
        manager.recordCitizenExposure(citizenId, now);
        if (turns) {
            manager.beginCitizenOnset(citizenId, feeder.getUniqueId());
        }
    }

    /** Door 3 survival rule, continued: dying during onset cancels the turning. */
    @EventHandler
    public void onVictimDeath(EntityDeathEvent event) {
        if (event.getEntity() instanceof Player victim) {
            manager().cancelOnsetOnDeath(victim.getUniqueId());
        }
    }

    /**
     * WEREWOLF DOOR 3 (1.4.23): a werewolf in wolf form dealing melee
     * damage to a player may turn them — no consent, no intent, and the
     * attacker is never notified (the vampire accident's honesty rules,
     * mirrored). The pure trigger/decision live in WerewolfLogic; the
     * onset is the shared staged onset carrying WEREWOLF, so completion
     * flips Subrace Unity exactly as a vampire accident does. A victim
     * carrying EITHER curse never rolls (mutual exclusion); a live
     * Faith blessing makes the chance 0, fail-closed as for vampires.
     */
    private void maybeWerewolfInfection(Player attacker, Player victim, boolean melee) {
        RaceManager manager = manager();
        boolean inWolfForm = plugin.getMorphManager() != null
                && plugin.getMorphManager().activeForm(attacker.getUniqueId()) == MorphForm.WOLF;
        if (!WerewolfLogic.infectionAccrues(manager.isWerewolf(attacker), inWolfForm, melee, true)) return;
        if (victim.getUniqueId().equals(attacker.getUniqueId())) return;
        var cfg = plugin.getConfig();
        long now = System.currentTimeMillis();
        boolean alreadyCursed = manager.carriesSubrace(victim.getUniqueId());
        if (alreadyCursed || manager.onsetOf(victim.getUniqueId()) != null) {
            manager.recordExposure(victim.getUniqueId(), now);
            return;
        }
        int prior = manager.exposureCountInWindow(victim.getUniqueId(),
                cfg.getLong("werewolf.accidental-window-days", 7L) * 86_400_000L);
        boolean blessed = plugin.getFaithHook().blessingBlocksTurning(victim.getUniqueId());
        boolean survived = SubraceLogic.victimSurvives(victim.isDead(), victim.getHealth());
        boolean turns = WerewolfLogic.infectionTurnOccurs(random.nextDouble(),
                cfg.getDouble("werewolf.accidental-chance", 0.02), prior,
                cfg.getDouble("werewolf.accidental-accumulation-step", 0.5),
                blessed, false, survived);
        manager.recordExposure(victim.getUniqueId(), now);
        if (turns && manager.beginOnset(victim.getUniqueId(), attacker.getUniqueId(), Subrace.WEREWOLF)) {
            victim.sendMessage(Component.text(
                    "A fever settles under your skin where the wolf's teeth were. "
                            + "Something has taken root. (/race status)", NamedTextColor.GOLD));
            plugin.getAnnalsHook().record("ACCIDENTAL_TURNING_ONSET",
                    "An accidental werewolf infection took root in " + victim.getName()
                            + " under a wolf's teeth (sire recorded, ACCIDENTAL).");
        }
    }

    /**
     * Chorus-style short hop after drinking enderman blood: a handful of
     * random 2-4 block offsets, landing only on a safe spot (solid ground,
     * air at feet and head, no lava). No safe spot in the attempts = no hop.
     */
    private void endermanBlink(Player player) {
        var cfg = plugin.getConfig();
        int attempts = cfg.getInt("vampire.feed.enderman-blink-attempts", 8);
        double minRange = cfg.getDouble("vampire.feed.enderman-blink-min-range", 2.0);
        double maxRange = cfg.getDouble("vampire.feed.enderman-blink-max-range", 4.0);
        org.bukkit.Location start = player.getLocation();

        for (int i = 0; i < attempts; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double dist = minRange + random.nextDouble() * (maxRange - minRange);
            org.bukkit.Location dest = start.clone().add(Math.cos(angle) * dist, 0, Math.sin(angle) * dist);
            // Settle to the ground (same idiom as Flame Leap): drop up to 3
            // blocks looking for footing, never hop up through a ceiling.
            for (int d = 0; d < 3; d++) {
                if (dest.clone().add(0, -1, 0).getBlock().getType().isSolid()) break;
                dest.add(0, -1, 0);
            }
            org.bukkit.block.Block feet = dest.getBlock();
            org.bukkit.block.Block head = dest.clone().add(0, 1, 0).getBlock();
            org.bukkit.block.Block ground = dest.clone().add(0, -1, 0).getBlock();
            if (feet.getType().isSolid() || head.getType().isSolid()) continue;
            if (!ground.getType().isSolid()) continue; // no footing - void or long fall
            if (feet.getType() == Material.LAVA || ground.getType() == Material.LAVA) continue;

            dest.setYaw(start.getYaw());
            dest.setPitch(start.getPitch());
            player.getWorld().spawnParticle(Particle.PORTAL, start.clone().add(0, 1, 0), 25, 0.4, 0.6, 0.4, 0.2);
            player.getWorld().playSound(start, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
            player.teleport(dest);
            player.setFallDistance(0);
            player.getWorld().spawnParticle(Particle.PORTAL, dest.clone().add(0, 1, 0), 25, 0.4, 0.6, 0.4, 0.2);
            player.playSound(dest, Sound.ENTITY_ENDERMAN_TELEPORT, 1.0f, 1.0f);
            return;
        }
    }

    // ---------------------------------------------------------------- drops

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Race race = manager().getRace(player);
        if (race == null) return;
        var block = event.getBlock();
        ItemStack tool = player.getInventory().getItemInMainHand();

        if (race == Race.DWARF && ORES.contains(block.getType())) {
            var drops = block.getDrops(tool, player);
            if (!drops.isEmpty() && random.nextDouble() < plugin.getConfig().getDouble("dwarf.ore-double-chance", 0.15)) {
                for (ItemStack drop : drops) {
                    block.getWorld().dropItemNaturally(block.getLocation(), drop.clone());
                }
            }
        } else if (race == Race.HALFLING
                && block.getBlockData() instanceof org.bukkit.block.data.Ageable ageable
                && ageable.getAge() >= ageable.getMaximumAge()) {
            var drops = block.getDrops(tool, player);
            if (!drops.isEmpty() && random.nextDouble() < plugin.getConfig().getDouble("halfling.crop-double-chance", 0.25)) {
                for (ItemStack drop : drops) {
                    block.getWorld().dropItemNaturally(block.getLocation(), drop.clone());
                }
            }
        }
    }

    // --------------------------------------------------------------- potions

    @EventHandler(ignoreCancelled = true)
    public void onRegain(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        if (manager().getRace(player) != Race.TIEFLING) return;
        if (event.getRegainReason() == EntityRegainHealthEvent.RegainReason.MAGIC) {
            event.setAmount(event.getAmount() * plugin.getConfig().getDouble("tiefling.potion-heal-multiplier", 0.75));
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onSplash(PotionSplashEvent event) {
        // A thrall witch's splash must not dose its owner or his faction:
        // zero the intensity for protected players before anything else
        // reads the splash (the damage backstop cannot see potion effects).
        if (event.getPotion().getShooter() instanceof Entity shooter) {
            UUID owner = plugin.getSpellManager().getThrallOwner(shooter);
            if (owner != null) {
                for (LivingEntity affected : event.getAffectedEntities()) {
                    if (affected instanceof Player player && thrallProtected(owner, player)) {
                        event.setIntensity(player, 0.0);
                    }
                }
            }
        }

        ItemStack item = event.getPotion().getItem();
        boolean isWater = false;
        if (item.getItemMeta() instanceof PotionMeta meta) {
            isWater = meta.getBasePotionType() == PotionType.WATER;
        }
        if (!isWater) return;
        double dmg = plugin.getConfig().getDouble("demon.splash-water-damage", 3.0);
        for (LivingEntity affected : event.getAffectedEntities()) {
            if (affected instanceof Player player && manager().getRace(player) == Race.DEMON
                    && event.getIntensity(player) > 0) {
                // A warded Blood Demon shrugs splash water off like any rain.
                if (manager().isBloodDemon(player.getUniqueId())
                        && manager().isWarded(player.getUniqueId())) {
                    continue;
                }
                player.damage(dmg);
            }
        }
    }

    // ---------------------------------------------------------------- thrall

    /** Owner + faction-mate test shared by every thrall guard. */
    private boolean thrallProtected(UUID thrallOwner, Player player) {
        return player.getUniqueId().equals(thrallOwner)
                || plugin.getFactionsHook().sameFaction(thrallOwner, player.getUniqueId());
    }

    /**
     * The thrall behind a damage source, if any: the thrall itself, a
     * projectile it fired, or an effect cloud it created. Null otherwise.
     */
    private Entity thrallSource(Entity damager) {
        if (damager == null) return null;
        if (plugin.getSpellManager().isThrall(damager)) return damager;
        if (damager instanceof Projectile projectile
                && projectile.getShooter() instanceof Entity shooter
                && plugin.getSpellManager().isThrall(shooter)) {
            return shooter;
        }
        if (damager instanceof AreaEffectCloud cloud
                && cloud.getSource() instanceof Entity source
                && plugin.getSpellManager().isThrall(source)) {
            return source;
        }
        return null;
    }

    /** A thrall-sourced lingering cloud never applies its effect to the owner's faction. */
    @EventHandler(ignoreCancelled = true)
    public void onThrallCloud(AreaEffectCloudApplyEvent event) {
        if (!(event.getEntity().getSource() instanceof Entity source)) return;
        UUID owner = plugin.getSpellManager().getThrallOwner(source);
        if (owner == null) return;
        event.getAffectedEntities().removeIf(e -> e instanceof Player player && thrallProtected(owner, player));
    }

    @EventHandler
    public void onThrallDeath(EntityDeathEvent event) {
        if (plugin.getSpellManager().isThrall(event.getEntity())) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            plugin.getSpellManager().unregisterThrall(event.getEntity());
        }
        // PACK HOWL (1.4.23): a summoned pack wolf drops no loot and no XP.
        if (plugin.getSpellManager().isPackWolf(event.getEntity())) {
            event.getDrops().clear();
            event.setDroppedExp(0);
            plugin.getSpellManager().unregisterPackWolf(event.getEntity());
        }
    }
}
