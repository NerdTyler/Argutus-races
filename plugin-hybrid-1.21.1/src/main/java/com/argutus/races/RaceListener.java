package com.argutus.races;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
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
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;
import org.bukkit.projectiles.ProjectileSource;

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

    @EventHandler(ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent event) {
        // The sleep axis belongs to the subrace (conflict table): ANY vampire
        // cannot sleep, whatever their base race.
        // Stage 3 THE SHADOW re-attaches this axis in relapse: no sleep,
        // so phantom eligibility (insomnia) returns with it.
        if (manager().isVampire(event.getPlayer()) || manager().relapseSleepPhantom(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            event.getPlayer().sendActionBar(Component.text("Vampires do not sleep.", NamedTextColor.DARK_RED));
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
            // Lifesteal belongs to the vampire package (feeding axis): any
            // vampire, whatever the host race. Applied on final damage.
            if (manager().isVampire(attacker) || manager().relapseFeeding(attacker.getUniqueId())) {
                double heal = event.getFinalDamage() * cfg.getDouble("vampire.lifesteal-fraction", 0.20);
                if (heal > 0) {
                    var max = attacker.getAttribute(org.bukkit.attribute.Attribute.GENERIC_MAX_HEALTH);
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
    }
}
