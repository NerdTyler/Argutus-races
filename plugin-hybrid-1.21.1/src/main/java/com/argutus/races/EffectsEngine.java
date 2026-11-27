package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
 */
public class EffectsEngine implements Runnable {

    private final ArgutusRaces plugin;
    private final Random random = new Random();

    private final Map<UUID, Long> dryMillis = new HashMap<>();       // merfolk
    private final Map<UUID, Integer> photoSeconds = new HashMap<>(); // treant
    private final Map<UUID, Integer> flightSeconds = new HashMap<>();// aarakocra
    private final Map<UUID, Long> lastGateMessage = new HashMap<>(); // aarakocra msg throttle

    public EffectsEngine(ArgutusRaces plugin) {
        this.plugin = plugin;
    }

    @Override
    public void run() {
        var cfg = plugin.getConfig();
        RaceManager manager = plugin.getRaceManager();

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
                    // Strength and Speed stay night-gated.
                    desired.put(PotionEffectType.NIGHT_VISION, 0);
                    if (WorldState.isNight(player, plugin)) {
                        desired.put(PotionEffectType.STRENGTH, 0);
                        desired.put(PotionEffectType.SPEED, 0);
                    }
                    handleVampireSun(player);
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
                    handlePhotosynthesis(player);
                    handleVerdantPresence(player);
                }
                default -> {
                }
            }

            manager.reconcileEffects(player, desired);
        }

        manager.cleanupProvoked();
        plugin.getSpellManager().tickThralls();
    }

    // -------------------------------------------------------------- vampire

    private void handleVampireSun(Player player) {
        // Damage over time in direct sun. NO ignition, ever: fire ticks are
        // actively zeroed so the burn reads as withering, not burning.
        player.setFireTicks(0);
        if (!WorldState.inDirectSunlight(player)) return;
        if (player.isInWater()) return;
        if (WorldState.isRainingOn(player)) return;
        if (player.getInventory().getHelmet() != null) return;
        double dmg = plugin.getConfig().getDouble("vampire.sun-damage-per-tick", 1.0);
        if (dmg > 0) player.damage(dmg);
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
    }

    // ---------------------------------------------------------------- demon

    private void handleDemonWater(Player player) {
        boolean wet = player.isInWater() || WorldState.isRainingOn(player);
        if (!wet) return;
        double dmg = plugin.getConfig().getDouble("demon.water-damage-per-tick", 1.0);
        if (dmg > 0) player.damage(dmg);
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
            if (player.getFoodLevel() < 20) {
                player.setFoodLevel(player.getFoodLevel() + 1);
                player.setSaturation(Math.min(player.getFoodLevel(), player.getSaturation() + 0.5f));
            }
        }
        photoSeconds.put(uuid, accumulated);
    }

    private void handleVerdantPresence(Player player) {
        var cfg = plugin.getConfig();
        int radius = cfg.getInt("treant.verdant-radius", 8);
        int perTick = cfg.getInt("treant.verdant-blocks-per-tick", 3);
        Location center = player.getLocation();

        for (int i = 0; i < perTick; i++) {
            int dx = random.nextInt(radius * 2 + 1) - radius;
            int dz = random.nextInt(radius * 2 + 1) - radius;
            int dy = random.nextInt(5) - 2;
            Block block = center.clone().add(dx, dy, dz).getBlock();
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
