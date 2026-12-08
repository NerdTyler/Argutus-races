package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Ageable;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Monster;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Signature actives (SPEC "Spells"): one cast slot per player — a carried
 * Vampire subrace puts Summon Thrall in the slot, whatever the base race's
 * own active is. Also owns the thrall lifecycle (spawn, tick, release) and
 * the cast-adjacent runtime state (cooldowns, Dive Bomb, Halfling vanish).
 */
public class SpellManager implements Listener {

    private final ArgutusRaces plugin;
    private final Random random = new Random();
    private final NamespacedKey thrallOwnerKey;

    private final Map<UUID, Long> cooldowns = new HashMap<>();       // player -> cooldown expiry
    private final Map<UUID, Long> diveBombArmed = new HashMap<>();   // player -> armed until
    private final Map<UUID, Long> vanishUntil = new HashMap<>();     // player -> vanish expiry

    private static final class ThrallInfo {
        final UUID owner;
        final long expiry;
        ThrallInfo(UUID owner, long expiry) { this.owner = owner; this.expiry = expiry; }
    }

    private final Map<UUID, ThrallInfo> thralls = new HashMap<>();       // entity -> info
    private final Map<UUID, UUID> thrallByOwner = new HashMap<>();       // owner -> entity

    // PACK HOWL (1.4.23): the werewolf's summoned wolves — the thrall
    // lifecycle mirrored (one active pack per caster, recast replaces,
    // 30s service, no loot/XP, never targets the caster).
    private final NamespacedKey packOwnerKey;
    private final Map<UUID, ThrallInfo> packWolves = new HashMap<>();    // entity -> info
    private final Map<UUID, List<UUID>> packByOwner = new HashMap<>();   // owner -> entities

    public SpellManager(ArgutusRaces plugin) {
        this.plugin = plugin;
        this.thrallOwnerKey = new NamespacedKey(plugin, "thrall_owner");
        this.packOwnerKey = new NamespacedKey(plugin, "pack_owner");
    }

    // -------------------------------------------------------------- casting

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        if (!player.isSneaking()) return;
        if (player.getInventory().getItemInMainHand().getType() != Material.AIR) return;

        tryCast(player);
    }

    /**
     * The no-race cast refusal (NEW-A, 1.4.13): one wording for all
     * three cast entries — the hub Cast click, /race spell, and the
     * sneak + right-click gesture. It points the way the shipped
     * graph points: at the Choose Your Race door on the race hub,
     * the direction NEW-2 (1.4.11) established for the hub Cast
     * item's lore. The pre-L1 pointer ("/race menu") survived here
     * after that lore was fixed — on the very refusal the hub's own
     * Cast click produces — so the GUI-context refusal taught the
     * text door while the on-screen door sat one slot away.
     * "/race hub" is named because two of the three entries (gesture,
     * text) start with no screen open; the hub is where the door
     * lives. Static and Bukkit-free so the wording is unit-testable,
     * like MenuManager.castNoRaceLore.
     */
    static String noRaceCastRefusal() {
        return "Pick a race first — the Choose Your Race door on the race hub (/race hub) opens the picker.";
    }

    /** The /race spell entry point — the same cast path as the interact gesture. */
    public void tryCast(Player player) {
        // 1.4.17: no spellcraft in form — the shape has no hands. This
        // guard sits on the ONE cast path, so the gesture, /race spell,
        // and the hub Cast click all honor it (the morph interact
        // cancellation alone could not reach the command/GUI entries).
        if (plugin.getMorphManager() != null
                && plugin.getMorphManager().isMorphed(player.getUniqueId())) {
            player.sendActionBar(Component.text(
                    "The shape has no hands for spellcraft.", NamedTextColor.GRAY));
            return;
        }
        Race race = plugin.getRaceManager().getRace(player);
        if (race == null && !plugin.getRaceManager().isVampire(player)
                && !plugin.getRaceManager().isWerewolf(player)) {
            player.sendActionBar(Component.text(noRaceCastRefusal(), NamedTextColor.GOLD));
            return;
        }

        // The signature slot: a carried Vampire subrace puts Summon Thrall
        // in the slot, whatever the base race's own active is.
        String spellName = plugin.getRaceManager().spellNameOf(player.getUniqueId());
        long now = System.currentTimeMillis();
        long expiry = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < expiry) {
            long seconds = (expiry - now + 999) / 1000;
            player.sendActionBar(Component.text(
                    spellName + " is on cooldown (" + seconds + "s)", NamedTextColor.GRAY));
            return;
        }

        boolean cast = castSpell(player, race);
        if (cast) {
            long cdSeconds = cooldownSeconds(player, race);
            cooldowns.put(player.getUniqueId(), now + cdSeconds * 1000L);
            player.sendActionBar(Component.text("Cast " + spellName + "!",
                    plugin.getRaceManager().colorOf(player.getUniqueId())));
            player.playSound(player.getLocation(), Sound.ENTITY_ILLUSIONER_CAST_SPELL, 0.7f, 1.0f);
        }
    }

    private long cooldownSeconds(Player player, Race race) {
        var cfg = plugin.getConfig();
        if (plugin.getRaceManager().isWerewolf(player)) {
            return cfg.getLong("werewolf.spell.cooldown-seconds", 90);
        }
        if (plugin.getRaceManager().isVampire(player)) {
            return cfg.getLong("vampire.spell.cooldown-seconds", 90);
        }
        return switch (race) {
            case HUMAN -> cfg.getLong("spells.human.cooldown-seconds", 90);
            case ELF -> cfg.getLong("spells.elf.cooldown-seconds", 60);
            case DWARF -> cfg.getLong("spells.dwarf.cooldown-seconds", 90);
            case VAMPIRE -> cfg.getLong("vampire.spell.cooldown-seconds", 90);
            case WEREWOLF -> cfg.getLong("werewolf.spell.cooldown-seconds", 90);
            case ORC -> cfg.getLong("spells.orc.cooldown-seconds", 90);
            case HALFLING -> cfg.getLong("spells.halfling.cooldown-seconds", 75);
            case TIEFLING -> cfg.getLong("spells.tiefling.cooldown-seconds", 75);
            case MERFOLK -> cfg.getLong("spells.merfolk.cooldown-seconds", 60);
            case DEMON -> cfg.getLong("spells.demon.cooldown-seconds", 60);
            case AARAKOCRA -> cfg.getLong("spells.aarakocra.cooldown-seconds", 45);
            case TREANT -> cfg.getLong("spells.treant.cooldown-seconds", 75);
        };
    }

    public long cooldownRemainingSeconds(Player player) {
        long expiry = cooldowns.getOrDefault(player.getUniqueId(), 0L);
        long remaining = expiry - System.currentTimeMillis();
        return remaining <= 0 ? 0 : (remaining + 999) / 1000;
    }

    private boolean castSpell(Player player, Race race) {
        var cfg = plugin.getConfig();
        // Slot rule first: any vampire casts Summon Thrall, not the host
        // race's active (the subrace wins the slot while it is carried).
        if (plugin.getRaceManager().isVampire(player)) {
            spawnThrall(player);
            return true;
        }
        // The werewolf's slot (1.4.23): Pack Howl, winner-take-all over
        // the base race's active exactly as Thrall is for vampires.
        if (plugin.getRaceManager().isWerewolf(player)) {
            spawnPack(player);
            return true;
        }
        switch (race) {
            case HUMAN -> {
                double heal = cfg.getDouble("spells.human.heal", 6.0);
                healPlayer(player, heal);
                int secs = cfg.getInt("spells.human.speed-seconds", 10);
                player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, secs * 20, 0));
                return true;
            }
            case ELF -> {
                double range = cfg.getDouble("spells.elf.range", 12.0);
                int rootSecs = cfg.getInt("spells.elf.root-seconds", 3);
                RayTraceResult hit = player.getWorld().rayTraceEntities(
                        player.getEyeLocation(), player.getLocation().getDirection(), range, 0.5,
                        e -> e instanceof LivingEntity && !e.getUniqueId().equals(player.getUniqueId()));
                if (hit == null || !(hit.getHitEntity() instanceof LivingEntity target)) {
                    player.sendActionBar(Component.text("Entangle: no target in range.", NamedTextColor.GRAY));
                    return false;
                }
                target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, rootSecs * 20, 127, false, false));
                target.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, target.getLocation().add(0, 1, 0),
                        20, 0.4, 0.6, 0.4, 0);
                return true;
            }
            case DWARF -> {
                int secs = cfg.getInt("spells.dwarf.duration-seconds", 6);
                player.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, secs * 20, 2));
                player.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, secs * 20, 0));
                return true;
            }
            case VAMPIRE -> {
                spawnThrall(player);
                return true;
            }
            case WEREWOLF -> {
                spawnPack(player);
                return true;
            }
            case ORC -> {
                int secs = cfg.getInt("spells.orc.duration-seconds", 8);
                double radius = cfg.getDouble("spells.orc.ally-radius", 8.0);
                player.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, secs * 20, 1));
                player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, secs * 20, 0));
                for (Entity e : player.getNearbyEntities(radius, radius, radius)) {
                    if (e instanceof Player ally && !ally.getUniqueId().equals(player.getUniqueId())) {
                        ally.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, secs * 20, 0));
                    }
                }
                player.getWorld().playSound(player.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 0.7f);
                return true;
            }
            case HALFLING -> {
                int secs = cfg.getInt("spells.halfling.duration-seconds", 6);
                player.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, secs * 20, 0, false, false));
                vanishUntil.put(player.getUniqueId(), System.currentTimeMillis() + secs * 1000L);
                return true;
            }
            case TIEFLING -> {
                double radius = cfg.getDouble("spells.tiefling.radius", 5.0);
                double dmg = cfg.getDouble("spells.tiefling.damage", 4.0);
                int fireTicks = cfg.getInt("spells.tiefling.fire-ticks", 100);
                for (Entity e : player.getNearbyEntities(radius, radius, radius)) {
                    if (e instanceof LivingEntity living && (e instanceof Monster || e instanceof Player)) {
                        living.setFireTicks(Math.max(living.getFireTicks(), fireTicks));
                        living.damage(dmg, player);
                    }
                }
                player.getWorld().spawnParticle(Particle.FLAME, player.getLocation().add(0, 1, 0),
                        40, 1.6, 0.8, 1.6, 0.05);
                return true;
            }
            case MERFOLK -> {
                double radius = cfg.getDouble("spells.merfolk.radius", 6.0);
                double power = cfg.getDouble("spells.merfolk.knockback", 1.3);
                int slowSecs = cfg.getInt("spells.merfolk.slow-seconds", 4);
                for (Entity e : player.getNearbyEntities(radius, radius, radius)) {
                    if (e instanceof LivingEntity living && (e instanceof Monster || e instanceof Player)) {
                        Vector away = living.getLocation().toVector().subtract(player.getLocation().toVector());
                        away.setY(0);
                        if (away.lengthSquared() < 0.01) away = new Vector(0, 0, 1);
                        away.normalize().multiply(power).setY(0.35);
                        living.setVelocity(away);
                        living.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, slowSecs * 20, 0));
                    }
                }
                player.getWorld().spawnParticle(Particle.SPLASH, player.getLocation().add(0, 1, 0),
                        60, 2.0, 0.8, 2.0, 0.2);
                plugin.getEngine().resetDryOut(player.getUniqueId());
                return true;
            }
            case DEMON -> {
                return flameLeap(player);
            }
            case AARAKOCRA -> {
                if (!player.isFlying()) {
                    player.sendActionBar(Component.text("Dive Bomb requires flight.", NamedTextColor.GRAY));
                    return false;
                }
                int window = cfg.getInt("spells.aarakocra.window-seconds", 3);
                diveBombArmed.put(player.getUniqueId(), System.currentTimeMillis() + window * 1000L);
                player.sendActionBar(Component.text("Dive Bomb armed - strike!", NamedTextColor.GRAY));
                return true;
            }
            case TREANT -> {
                double radius = cfg.getDouble("spells.treant.radius", 6.0);
                double heal = cfg.getDouble("spells.treant.heal", 4.0);
                int limit = cfg.getInt("spells.treant.bonemeal-limit", 48);
                healPlayer(player, heal);
                for (Entity e : player.getNearbyEntities(radius, radius, radius)) {
                    if (e instanceof Player ally) healPlayer(ally, heal);
                }
                int applied = 0;
                Location center = player.getLocation();
                int r = (int) Math.ceil(radius);
                outer:
                for (int x = -r; x <= r; x++) {
                    for (int y = -2; y <= 2; y++) {
                        for (int z = -r; z <= r; z++) {
                            if (applied >= limit) break outer;
                            Block block = center.clone().add(x, y, z).getBlock();
                            if (block.getBlockData() instanceof Ageable
                                    || block.getType() == Material.GRASS_BLOCK
                                    || block.getType().name().endsWith("_SAPLING")) {
                                if (block.applyBoneMeal(BlockFace.UP)) applied++;
                            }
                        }
                    }
                }
                player.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, center.clone().add(0, 1, 0),
                        30, 2.0, 1.0, 2.0, 0);
                return true;
            }
        }
        return false;
    }

    private void healPlayer(Player player, double amount) {
        var max = player.getAttribute(org.bukkit.attribute.Attribute.GENERIC_MAX_HEALTH);
        double maxHealth = max != null ? max.getValue() : 20.0;
        player.setHealth(Math.min(maxHealth, player.getHealth() + amount));
    }

    private boolean flameLeap(Player player) {
        var cfg = plugin.getConfig();
        double range = cfg.getDouble("spells.demon.range", 10.0);
        Location start = player.getLocation();
        Vector dir = start.getDirection().normalize();

        // Walk the ray to the furthest passable spot, then settle to ground.
        Location best = start.clone();
        for (double d = 0.5; d <= range; d += 0.5) {
            Location candidate = start.clone().add(dir.clone().multiply(d));
            Block feet = candidate.getBlock();
            Block head = candidate.clone().add(0, 1, 0).getBlock();
            if (feet.getType().isSolid() || head.getType().isSolid()) break;
            best = candidate;
        }
        // Find ground below (up to 12 down); keep yaw/pitch.
        Location dest = best.clone();
        for (int i = 0; i < 12; i++) {
            Block below = dest.clone().add(0, -1, 0).getBlock();
            if (below.getType().isSolid()) break;
            dest.add(0, -1, 0);
        }
        dest.setYaw(start.getYaw());
        dest.setPitch(0);

        player.getWorld().spawnParticle(Particle.FLAME, start.clone().add(0, 1, 0), 25, 0.4, 0.6, 0.4, 0.03);
        player.teleport(dest);
        player.setFallDistance(0);
        player.getWorld().spawnParticle(Particle.FLAME, dest.clone().add(0, 1, 0), 35, 0.6, 0.6, 0.6, 0.03);
        player.playSound(dest, Sound.ENTITY_BLAZE_SHOOT, 0.8f, 0.8f);

        double igniteRadius = cfg.getDouble("spells.demon.ignite-radius", 3.0);
        int igniteTicks = cfg.getInt("spells.demon.ignite-ticks", 60);
        for (Entity e : player.getNearbyEntities(igniteRadius, igniteRadius, igniteRadius)) {
            if (e instanceof LivingEntity living && (e instanceof Monster || e instanceof Player)) {
                living.setFireTicks(Math.max(living.getFireTicks(), igniteTicks));
            }
        }
        // Ignite the ground itself, but only on a non-flammable surface so the
        // fire burns out in place instead of spreading into builds.
        Block ground = dest.clone().add(0, -1, 0).getBlock();
        Block feetBlock = dest.getBlock();
        if (feetBlock.getType() == Material.AIR && ground.getType().isSolid() && !ground.getType().isFlammable()) {
            feetBlock.setType(Material.FIRE);
        }
        return true;
    }

    // --------------------------------------------------------- dive bomb etc

    public void tryDiveBombHit(Player attacker, EntityDamageByEntityEvent event) {
        Long until = diveBombArmed.get(attacker.getUniqueId());
        if (until == null) return;
        if (System.currentTimeMillis() > until || !attacker.isFlying()) {
            diveBombArmed.remove(attacker.getUniqueId());
            return;
        }
        var cfg = plugin.getConfig();
        event.setDamage(event.getDamage() * cfg.getDouble("spells.aarakocra.damage-multiplier", 2.0));
        if (event.getEntity() instanceof LivingEntity victim) {
            Vector away = victim.getLocation().toVector().subtract(attacker.getLocation().toVector());
            away.setY(0);
            if (away.lengthSquared() < 0.01) away = attacker.getLocation().getDirection().setY(0);
            away.normalize().multiply(cfg.getDouble("spells.aarakocra.knockback", 1.5)).setY(0.5);
            victim.setVelocity(away);
        }
        diveBombArmed.remove(attacker.getUniqueId());
        attacker.sendActionBar(Component.text("Dive Bomb hit!", NamedTextColor.GRAY));
    }

    public void breakVanishIfActive(Player player) {
        Long until = vanishUntil.get(player.getUniqueId());
        if (until == null) return;
        vanishUntil.remove(player.getUniqueId());
        if (System.currentTimeMillis() <= until) {
            player.removePotionEffect(PotionEffectType.INVISIBILITY);
        }
    }

    public void clearPlayerState(UUID uuid) {
        diveBombArmed.remove(uuid);
        vanishUntil.remove(uuid);
    }

    // --------------------------------------------------------------- thralls

    public boolean isThrall(Entity entity) {
        return entity.getPersistentDataContainer().has(thrallOwnerKey, PersistentDataType.STRING)
                || entity.getScoreboardTags().contains("argutus_thrall");
    }

    public UUID getThrallOwner(Entity entity) {
        String raw = entity.getPersistentDataContainer().get(thrallOwnerKey, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private void spawnThrall(Player vampire) {
        var cfg = plugin.getConfig();
        // One active summon per vampire: recasting replaces it.
        UUID old = thrallByOwner.remove(vampire.getUniqueId());
        if (old != null) {
            thralls.remove(old);
            Entity oldEntity = Bukkit.getEntity(old);
            if (oldEntity != null) oldEntity.remove();
        }

        List<String> poolNames = cfg.getStringList("vampire.spell.pool");
        List<EntityType> pool = new ArrayList<>();
        for (String name : poolNames) {
            try {
                EntityType type = EntityType.valueOf(name.trim().toUpperCase());
                if (type != EntityType.CREEPER && type != EntityType.ENDERMAN) pool.add(type);
            } catch (IllegalArgumentException ignored) {
            }
        }
        if (pool.isEmpty()) pool = List.of(EntityType.ZOMBIE);
        EntityType chosen = pool.get(random.nextInt(pool.size()));

        double angle = random.nextDouble() * Math.PI * 2;
        Location spawnLoc = vampire.getLocation().add(Math.cos(angle) * 1.5, 0.2, Math.sin(angle) * 1.5);
        Entity entity = vampire.getWorld().spawnEntity(spawnLoc, chosen);
        if (!(entity instanceof LivingEntity living)) {
            entity.remove();
            return;
        }
        living.getPersistentDataContainer().set(thrallOwnerKey, PersistentDataType.STRING,
                vampire.getUniqueId().toString());
        living.addScoreboardTag("argutus_thrall");
        living.setRemoveWhenFarAway(false);
        living.setCustomNameVisible(true);
        living.customName(Component.text("Thrall of " + vampire.getName(), NamedTextColor.DARK_RED));

        // Sun-proof the undead so a noon summon is not instantly useless.
        String typeName = chosen.name();
        if (typeName.contains("ZOMBIE") || typeName.contains("SKELETON") || typeName.equals("STRAY")
                || typeName.equals("HUSK") || typeName.equals("DROWNED")) {
            var helm = new org.bukkit.inventory.ItemStack(Material.LEATHER_HELMET);
            if (living.getEquipment() != null) living.getEquipment().setHelmet(helm);
        }

        long durationMillis = cfg.getLong("vampire.spell.duration-seconds", 30L) * 1000L;
        thralls.put(living.getUniqueId(), new ThrallInfo(vampire.getUniqueId(), System.currentTimeMillis() + durationMillis));
        thrallByOwner.put(vampire.getUniqueId(), living.getUniqueId());

        if (living instanceof Mob mob) {
            LivingEntity initial = pickTarget(vampire, living);
            if (initial != null) mob.setTarget(initial);
        }
        living.getWorld().spawnParticle(Particle.PORTAL, living.getLocation().add(0, 1, 0), 30, 0.4, 0.8, 0.4, 0.2);
        vampire.sendActionBar(Component.text("A " + chosen.name().toLowerCase().replace('_', ' ')
                + " rises to serve you.", NamedTextColor.DARK_RED));
    }

    private LivingEntity pickTarget(Player vampire, LivingEntity thrall) {
        // The look-ray filter excludes the vampire, other thralls, and any
        // member of the vampire's faction (Tyler, 2026-11-28) — a vampire
        // staring straight at a faction mate gets no target lock on them.
        RayTraceResult hit = vampire.getWorld().rayTraceEntities(
                vampire.getEyeLocation(), vampire.getLocation().getDirection(), 24.0, 0.5,
                e -> e instanceof LivingEntity && !e.getUniqueId().equals(vampire.getUniqueId()) && !isThrall(e)
                        && !(e instanceof Player target
                             && plugin.getFactionsHook().sameFaction(vampire.getUniqueId(), target.getUniqueId())));
        if (hit != null && hit.getHitEntity() instanceof LivingEntity living) return living;
        LivingEntity best = null;
        double bestDist = 12 * 12;
        for (Entity e : thrall.getNearbyEntities(12, 12, 12)) {
            if (e instanceof Monster monster && !isThrall(e)) {
                double d = e.getLocation().distanceSquared(thrall.getLocation());
                if (d < bestDist) {
                    bestDist = d;
                    best = monster;
                }
            }
        }
        return best;
    }

    /** Engine tick: expire, clean up and re-target thralls. */
    public void tickThralls() {
        if (thralls.isEmpty()) return;
        long now = System.currentTimeMillis();
        List<UUID> dead = new ArrayList<>();
        for (Map.Entry<UUID, ThrallInfo> entry : new ArrayList<>(thralls.entrySet())) {
            UUID entityId = entry.getKey();
            ThrallInfo info = entry.getValue();
            Entity entity = Bukkit.getEntity(entityId);
            if (entity == null || entity.isDead() || now > info.expiry) {
                if (entity != null && !entity.isDead()) {
                    entity.getWorld().spawnParticle(Particle.PORTAL, entity.getLocation().add(0, 1, 0),
                            20, 0.4, 0.8, 0.4, 0.2);
                    entity.remove();
                }
                dead.add(entityId);
                continue;
            }
            if (entity instanceof Mob mob) {
                Player owner = Bukkit.getPlayer(info.owner);
                LivingEntity target = mob.getTarget();
                // Live faction check: a target who has become the owner's
                // faction mate since acquisition (or was acquired before
                // the guard) is dropped at once, then retargeted below.
                if (target instanceof Player targetPlayer
                        && plugin.getFactionsHook().sameFaction(info.owner, targetPlayer.getUniqueId())) {
                    mob.setTarget(null);
                    target = null;
                }
                if (target == null || target.isDead()) {
                    if (owner != null) {
                        LivingEntity next = pickTarget(owner, mob);
                        if (next != null) mob.setTarget(next);
                    }
                }
                // Leash: never let a thrall wander off from its master.
                if (owner != null && owner.getWorld().equals(mob.getWorld())
                        && mob.getLocation().distanceSquared(owner.getLocation()) > 32 * 32) {
                    mob.teleport(owner.getLocation().add(1.5, 0, 0));
                }
            }
        }
        for (UUID id : dead) {
            ThrallInfo info = thralls.remove(id);
            if (info != null) thrallByOwner.remove(info.owner, id);
        }
    }

    public void unregisterThrall(Entity entity) {
        ThrallInfo info = thralls.remove(entity.getUniqueId());
        if (info != null) thrallByOwner.remove(info.owner, entity.getUniqueId());
    }

    /**
     * Cure corollary: when the subrace lifts, Summon Thrall goes with it —
     * a summoned thrall is RELEASED (dismissed where it stands), never
     * killed, and the record of its service ends there.
     */
    public void releaseThrall(UUID owner) {
        UUID entityId = thrallByOwner.remove(owner);
        if (entityId == null) return;
        thralls.remove(entityId);
        Entity entity = Bukkit.getEntity(entityId);
        if (entity != null && !entity.isDead()) {
            entity.getWorld().spawnParticle(Particle.PORTAL, entity.getLocation().add(0, 1, 0),
                    20, 0.4, 0.8, 0.4, 0.2);
            entity.remove();
        }
    }

    // ------------------------------------------------------------ pack howl

    public boolean isPackWolf(Entity entity) {
        return entity.getPersistentDataContainer().has(packOwnerKey, PersistentDataType.STRING)
                || entity.getScoreboardTags().contains("argutus_pack_wolf");
    }

    public UUID getPackOwner(Entity entity) {
        String raw = entity.getPersistentDataContainer().get(packOwnerKey, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** PACK HOWL: summon the pack — config-count wolves, 30s service, replacing any standing pack. */
    private void spawnPack(Player werewolf) {
        var cfg = plugin.getConfig();
        releasePack(werewolf.getUniqueId()); // one active pack at a time; recast replaces
        int count = Math.max(1, cfg.getInt("werewolf.spell.wolves", 2));
        long durationMillis = cfg.getLong("werewolf.spell.duration-seconds", 30L) * 1000L;
        List<UUID> mine = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double angle = random.nextDouble() * Math.PI * 2;
            Location spawnLoc = werewolf.getLocation().add(Math.cos(angle) * 1.5, 0.2, Math.sin(angle) * 1.5);
            Entity entity = werewolf.getWorld().spawnEntity(spawnLoc, EntityType.WOLF);
            if (!(entity instanceof org.bukkit.entity.Wolf wolf)) {
                entity.remove();
                continue;
            }
            wolf.setTamed(true);
            wolf.setOwner(werewolf);
            wolf.getPersistentDataContainer().set(packOwnerKey, PersistentDataType.STRING,
                    werewolf.getUniqueId().toString());
            wolf.addScoreboardTag("argutus_pack_wolf");
            wolf.setRemoveWhenFarAway(false);
            wolf.setCustomNameVisible(true);
            wolf.customName(Component.text("Pack wolf of " + werewolf.getName(), NamedTextColor.GOLD));
            packWolves.put(wolf.getUniqueId(),
                    new ThrallInfo(werewolf.getUniqueId(), System.currentTimeMillis() + durationMillis));
            mine.add(wolf.getUniqueId());
            wolf.getWorld().spawnParticle(Particle.SMOKE, wolf.getLocation().add(0, 0.6, 0), 20, 0.3, 0.4, 0.3, 0.05);
        }
        if (!mine.isEmpty()) {
            packByOwner.put(werewolf.getUniqueId(), mine);
            werewolf.sendActionBar(Component.text("The pack answers your howl.", NamedTextColor.GOLD));
            werewolf.getWorld().playSound(werewolf.getLocation(), Sound.ENTITY_WOLF_AMBIENT, 0.8f, 1.0f);
        }
    }

    /** Engine tick: expire, clean up and re-target pack wolves (the thrall tick, mirrored). */
    public void tickPack() {
        if (packWolves.isEmpty()) return;
        long now = System.currentTimeMillis();
        List<UUID> dead = new ArrayList<>();
        for (Map.Entry<UUID, ThrallInfo> entry : new ArrayList<>(packWolves.entrySet())) {
            UUID entityId = entry.getKey();
            ThrallInfo info = entry.getValue();
            Entity entity = Bukkit.getEntity(entityId);
            if (entity == null || entity.isDead() || now > info.expiry) {
                if (entity != null && !entity.isDead()) {
                    entity.getWorld().spawnParticle(Particle.SMOKE, entity.getLocation().add(0, 0.6, 0),
                            16, 0.3, 0.4, 0.3, 0.05);
                    entity.remove();
                }
                dead.add(entityId);
                continue;
            }
            if (entity instanceof Mob mob) {
                Player owner = Bukkit.getPlayer(info.owner);
                LivingEntity target = mob.getTarget();
                // A pack wolf NEVER targets its caster (WerewolfLogic's rule).
                if (target != null && !WerewolfLogic.packTargetAllowed(
                        target.getUniqueId().equals(info.owner))) {
                    mob.setTarget(null);
                    target = null;
                }
                if ((target == null || target.isDead()) && owner != null) {
                    LivingEntity next = pickTarget(owner, mob);
                    if (next != null && WerewolfLogic.packTargetAllowed(
                            next.getUniqueId().equals(info.owner))) {
                        mob.setTarget(next);
                    }
                }
                if (owner != null && owner.getWorld().equals(mob.getWorld())
                        && mob.getLocation().distanceSquared(owner.getLocation()) > 32 * 32) {
                    mob.teleport(owner.getLocation().add(1.5, 0, 0));
                }
            }
        }
        for (UUID id : dead) {
            ThrallInfo info = packWolves.remove(id);
            if (info != null) {
                List<UUID> mine = packByOwner.get(info.owner);
                if (mine != null) {
                    mine.remove(id);
                    if (mine.isEmpty()) packByOwner.remove(info.owner);
                }
            }
        }
    }

    public void unregisterPackWolf(Entity entity) {
        ThrallInfo info = packWolves.remove(entity.getUniqueId());
        if (info != null) {
            List<UUID> mine = packByOwner.get(info.owner);
            if (mine != null) {
                mine.remove(entity.getUniqueId());
                if (mine.isEmpty()) packByOwner.remove(info.owner);
            }
        }
    }

    /** Cure corollary (1.4.23): when the subrace lifts, Pack Howl goes with it — the pack is dismissed, never killed. */
    public void releasePack(UUID owner) {
        List<UUID> mine = packByOwner.remove(owner);
        if (mine == null) return;
        for (UUID entityId : mine) {
            packWolves.remove(entityId);
            Entity entity = Bukkit.getEntity(entityId);
            if (entity != null && !entity.isDead()) {
                entity.getWorld().spawnParticle(Particle.SMOKE, entity.getLocation().add(0, 0.6, 0),
                        16, 0.3, 0.4, 0.3, 0.05);
                entity.remove();
            }
        }
    }

    public void removeAllThralls() {
        for (UUID id : new ArrayList<>(thralls.keySet())) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) entity.remove();
        }
        thralls.clear();
        thrallByOwner.clear();
        for (UUID id : new ArrayList<>(packWolves.keySet())) {
            Entity entity = Bukkit.getEntity(id);
            if (entity != null) entity.remove();
        }
        packWolves.clear();
        packByOwner.clear();
    }
}
