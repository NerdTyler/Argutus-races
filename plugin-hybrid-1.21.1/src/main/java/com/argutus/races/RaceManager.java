package com.argutus.races;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

public class RaceManager {

    private final ArgutusRaces plugin;
    private final File dataFile;
    private YamlConfiguration data;

    private final Map<UUID, Race> races = new HashMap<>();
    private final Map<UUID, Boolean> kits = new HashMap<>();

    // Engine-managed potion effects (type -> amplifier) per player. Only effects
    // recorded here are ever removed by the plugin, so potions/beacons are safe.
    private final Map<UUID, Map<PotionEffectType, Integer>> managedEffects = new HashMap<>();

    // Fractional hunger-drain debt per player (positive = food points owed).
    private final Map<UUID, Double> drainDebt = new HashMap<>();

    // Mobs a vampire has attacked: mob UUID -> (vampire UUID -> expiry millis).
    private final Map<UUID, Map<UUID, Long>> provoked = new HashMap<>();

    private final NamespacedKey keyHealth;
    private final NamespacedKey keySpeed;
    private final NamespacedKey keyLuck;

    public RaceManager(ArgutusRaces plugin) {
        this.plugin = plugin;
        this.dataFile = new File(plugin.getDataFolder(), "players.yml");
        this.keyHealth = new NamespacedKey(plugin, "health");
        this.keySpeed = new NamespacedKey(plugin, "speed");
        this.keyLuck = new NamespacedKey(plugin, "luck");
        load();
    }

    // ------------------------------------------------------------------ data

    public void load() {
        races.clear();
        kits.clear();
        if (!dataFile.exists()) {
            data = new YamlConfiguration();
            return;
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        if (data.isConfigurationSection("players")) {
            for (String key : data.getConfigurationSection("players").getKeys(false)) {
                try {
                    UUID uuid = UUID.fromString(key);
                    Race race = Race.fromName(data.getString("players." + key + ".race"));
                    if (race != null) races.put(uuid, race);
                    kits.put(uuid, data.getBoolean("players." + key + ".kit", false));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
    }

    public void save() {
        for (Map.Entry<UUID, Race> e : races.entrySet()) {
            data.set("players." + e.getKey() + ".race", e.getValue().name());
        }
        for (Map.Entry<UUID, Boolean> e : kits.entrySet()) {
            data.set("players." + e.getKey() + ".kit", e.getValue());
        }
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save players.yml: " + ex.getMessage());
        }
    }

    public Race getRace(UUID uuid) {
        return races.get(uuid);
    }

    public Race getRace(Player player) {
        return races.get(player.getUniqueId());
    }

    public boolean hasRace(Player player) {
        return races.containsKey(player.getUniqueId());
    }

    public void setRace(Player player, Race race, boolean giveKitIfFirst) {
        races.put(player.getUniqueId(), race);
        clearManagedEffects(player);
        applyAttributes(player);
        updateTabPrefix(player);
        if (giveKitIfFirst && !kits.getOrDefault(player.getUniqueId(), false)) {
            giveKit(player, race);
            kits.put(player.getUniqueId(), true);
        }
        save();
    }

    /** Removes all race state for a player object going away (quit). */
    public void handleQuit(Player player) {
        managedEffects.remove(player.getUniqueId());
        drainDebt.remove(player.getUniqueId());
    }

    // ------------------------------------------------------------- attributes

    private void removeModifier(Player player, Attribute attribute, NamespacedKey key) {
        AttributeInstance inst = player.getAttribute(attribute);
        if (inst == null) return;
        Iterator<AttributeModifier> it = inst.getModifiers().iterator();
        while (it.hasNext()) {
            AttributeModifier mod = it.next();
            if (mod.getKey().equals(key)) {
                inst.removeModifier(mod);
            }
        }
    }

    private void addModifier(Player player, Attribute attribute, NamespacedKey key, double amount,
                             AttributeModifier.Operation op) {
        AttributeInstance inst = player.getAttribute(attribute);
        if (inst == null) return;
        inst.addModifier(new AttributeModifier(key, amount, op, EquipmentSlotGroup.ANY));
    }

    public void applyAttributes(Player player) {
        Race race = getRace(player);
        removeModifier(player, Attribute.GENERIC_MAX_HEALTH, keyHealth);
        removeModifier(player, Attribute.GENERIC_MOVEMENT_SPEED, keySpeed);
        removeModifier(player, Attribute.GENERIC_LUCK, keyLuck);

        if (race != null) {
            var cfg = plugin.getConfig();
            double health = switch (race) {
                case ELF -> cfg.getDouble("attributes.elf-health", -2);
                case DWARF -> cfg.getDouble("attributes.dwarf-health", 4);
                case ORC -> cfg.getDouble("attributes.orc-health", 6);
                case HALFLING -> cfg.getDouble("attributes.halfling-health", -2);
                case AARAKOCRA -> cfg.getDouble("attributes.aarakocra-health", -8);
                case TREANT -> cfg.getDouble("attributes.treant-health", 2);
                default -> 0;
            };
            if (health != 0) {
                addModifier(player, Attribute.GENERIC_MAX_HEALTH, keyHealth, health, AttributeModifier.Operation.ADD_NUMBER);
            }
            if (race == Race.ELF) {
                addModifier(player, Attribute.GENERIC_MOVEMENT_SPEED, keySpeed,
                        cfg.getDouble("attributes.elf-speed-multiplier", 0.10),
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            } else if (race == Race.DWARF) {
                addModifier(player, Attribute.GENERIC_MOVEMENT_SPEED, keySpeed,
                        cfg.getDouble("attributes.dwarf-speed-multiplier", -0.08),
                        AttributeModifier.Operation.MULTIPLY_SCALAR_1);
            }
            if (race == Race.HALFLING) {
                addModifier(player, Attribute.GENERIC_LUCK, keyLuck,
                        cfg.getDouble("attributes.halfling-luck", 1.0),
                        AttributeModifier.Operation.ADD_NUMBER);
            }
        }

        AttributeInstance maxHealth = player.getAttribute(Attribute.GENERIC_MAX_HEALTH);
        if (maxHealth != null && player.getHealth() > maxHealth.getValue()) {
            player.setHealth(maxHealth.getValue());
        }

        // Flight permission is (re)granted/removed here; the engine gates it per-tick.
        if (player.getGameMode() == org.bukkit.GameMode.SURVIVAL
                || player.getGameMode() == org.bukkit.GameMode.ADVENTURE) {
            if (race == Race.AARAKOCRA) {
                player.setAllowFlight(true);
            } else {
                if (player.getAllowFlight()) player.setAllowFlight(false);
                if (player.isFlying()) player.setFlying(false);
            }
        }
    }

    // --------------------------------------------------------- managed effects

    /**
     * Reconciles the player's engine-managed effects with the desired set.
     * Only effects this plugin applied (and recorded) are ever removed.
     */
    public void reconcileEffects(Player player, Map<PotionEffectType, Integer> desired) {
        Map<PotionEffectType, Integer> current =
                managedEffects.computeIfAbsent(player.getUniqueId(), k -> new HashMap<>());

        Iterator<Map.Entry<PotionEffectType, Integer>> it = current.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<PotionEffectType, Integer> e = it.next();
            if (!desired.containsKey(e.getKey())) {
                player.removePotionEffect(e.getKey());
                it.remove();
            }
        }
        for (Map.Entry<PotionEffectType, Integer> e : desired.entrySet()) {
            PotionEffect existing = player.getPotionEffect(e.getKey());
            Integer recorded = current.get(e.getKey());
            boolean needApply = existing == null
                    || recorded == null
                    || recorded.intValue() != e.getValue().intValue()
                    || existing.getDuration() < 20 * 30;
            if (needApply) {
                player.addPotionEffect(new PotionEffect(e.getKey(), 20 * 60 * 30, e.getValue(), false, false, false));
                current.put(e.getKey(), e.getValue());
            }
        }
    }

    public void clearManagedEffects(Player player) {
        Map<PotionEffectType, Integer> current = managedEffects.remove(player.getUniqueId());
        if (current != null) {
            for (PotionEffectType type : current.keySet()) {
                player.removePotionEffect(type);
            }
        }
    }

    // ------------------------------------------------------------ hunger debt

    public double addDrainDebt(UUID uuid, double amount) {
        double debt = drainDebt.getOrDefault(uuid, 0.0) + amount;
        drainDebt.put(uuid, debt);
        return debt;
    }

    public void setDrainDebt(UUID uuid, double amount) {
        drainDebt.put(uuid, amount);
    }

    // --------------------------------------------------------------- provoked

    public void markProvoked(UUID mob, UUID vampire, long expiryMillis) {
        provoked.computeIfAbsent(mob, k -> new HashMap<>()).put(vampire, expiryMillis);
    }

    public boolean wasProvokedBy(UUID mob, UUID vampire) {
        Map<UUID, Long> byMob = provoked.get(mob);
        if (byMob == null) return false;
        Long expiry = byMob.get(vampire);
        return expiry != null && expiry > System.currentTimeMillis();
    }

    public void cleanupProvoked() {
        long now = System.currentTimeMillis();
        provoked.values().forEach(m -> m.values().removeIf(exp -> exp <= now));
        provoked.entrySet().removeIf(e -> e.getValue().isEmpty());
    }

    // ------------------------------------------------------------------ kits

    private ItemStack blackLeather(Material piece) {
        ItemStack item = new ItemStack(piece);
        if (item.getItemMeta() instanceof LeatherArmorMeta meta) {
            meta.setColor(Color.BLACK);
            item.setItemMeta(meta);
        }
        return item;
    }

    public void giveKit(Player player, Race race) {
        var inv = player.getInventory();
        switch (race) {
            case HUMAN -> {
                inv.addItem(new ItemStack(Material.BREAD, 8), new ItemStack(Material.TORCH, 16));
            }
            case ELF -> {
                inv.addItem(new ItemStack(Material.BOW), new ItemStack(Material.ARROW, 32));
            }
            case DWARF -> inv.addItem(new ItemStack(Material.IRON_PICKAXE));
            case ORC -> {
                inv.addItem(new ItemStack(Material.STONE_AXE),
                        new ItemStack(Material.LEATHER_HELMET), new ItemStack(Material.LEATHER_CHESTPLATE),
                        new ItemStack(Material.LEATHER_LEGGINGS), new ItemStack(Material.LEATHER_BOOTS));
            }
            case HALFLING -> inv.addItem(new ItemStack(Material.BREAD, 8), new ItemStack(Material.SHEARS));
            case VAMPIRE -> {
                inv.addItem(blackLeather(Material.LEATHER_HELMET), blackLeather(Material.LEATHER_CHESTPLATE),
                        blackLeather(Material.LEATHER_LEGGINGS), blackLeather(Material.LEATHER_BOOTS));
            }
            case TIEFLING -> inv.addItem(new ItemStack(Material.FLINT_AND_STEEL));
            case MERFOLK -> inv.addItem(new ItemStack(Material.BUCKET), new ItemStack(Material.FISHING_ROD));
            case DEMON -> inv.addItem(new ItemStack(Material.GOLDEN_SWORD));
            case AARAKOCRA -> {
                ItemStack boots = new ItemStack(Material.LEATHER_BOOTS);
                var meta = boots.getItemMeta();
                if (meta != null) {
                    meta.addEnchant(Enchantment.FEATHER_FALLING, 4, true);
                    boots.setItemMeta(meta);
                }
                inv.addItem(boots);
            }
            case TREANT -> inv.addItem(new ItemStack(Material.OAK_SAPLING, 4), new ItemStack(Material.BONE_MEAL, 8));
        }
    }

    // ---------------------------------------------------------------- prefix

    public void updateTabPrefix(Player player) {
        Race race = getRace(player);
        if (race == null) {
            player.playerListName(Component.text(player.getName()));
        } else {
            player.playerListName(
                    Component.text("[" + race.getDisplayName() + "] ", race.getColor())
                            .append(Component.text(player.getName(), NamedTextColor.WHITE)));
        }
    }

    public void refreshAllOnline() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            applyAttributes(p);
            updateTabPrefix(p);
        }
    }
}
