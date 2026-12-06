package com.argutus.races;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.entity.Player;

import java.util.Set;

/** Shared world-state checks used by the engine and listeners. */
public final class WorldState {

    private WorldState() {}

    private static final Set<Biome> OCEAN_BIOMES = Set.of(
            Biome.OCEAN, Biome.DEEP_OCEAN,
            Biome.COLD_OCEAN, Biome.DEEP_COLD_OCEAN,
            Biome.FROZEN_OCEAN, Biome.DEEP_FROZEN_OCEAN,
            Biome.LUKEWARM_OCEAN, Biome.DEEP_LUKEWARM_OCEAN,
            Biome.WARM_OCEAN);

    private static final Set<Biome> COLD_BIOMES = Set.of(
            Biome.SNOWY_PLAINS, Biome.SNOWY_TAIGA, Biome.SNOWY_BEACH, Biome.SNOWY_SLOPES,
            Biome.ICE_SPIKES, Biome.FROZEN_OCEAN, Biome.DEEP_FROZEN_OCEAN, Biome.FROZEN_RIVER,
            Biome.GROVE, Biome.JAGGED_PEAKS, Biome.FROZEN_PEAKS);

    public static boolean isNight(Player player, ArgutusRaces plugin) {
        long time = player.getWorld().getTime();
        long start = plugin.getConfig().getLong("vampire.night-start", 13000L);
        long end = plugin.getConfig().getLong("vampire.night-end", 23000L);
        return time >= start && time <= end;
    }

    public static boolean isDay(Player player) {
        long time = player.getWorld().getTime();
        return time < 13000L || time > 23000L;
    }

    /** Nothing overhead: the column's highest block does not rise above the feet. */
    static boolean skyExposed(Location loc) {
        return loc.getWorld().getHighestBlockYAt(loc) <= loc.getBlockY();
    }

    /** Standing in direct sunlight: daytime, fully sky-exposed, overworld. */
    public static boolean inDirectSunlight(Player player) {
        Location loc = player.getLocation();
        return SubraceLogic.sunExposed(
                player.getWorld().getEnvironment() == World.Environment.NORMAL,
                isDay(player),
                loc.getWorld().getHighestBlockYAt(loc),
                loc.getBlockY());
    }

    /** Raining and exposed to the sky. */
    public static boolean isRainingOn(Player player) {
        Location loc = player.getLocation();
        if (!player.getWorld().hasStorm()) return false;
        if (player.getWorld().getEnvironment() != World.Environment.NORMAL) return false;
        return skyExposed(loc);
    }

    public static boolean isDark(Player player, ArgutusRaces plugin) {
        int threshold = plugin.getConfig().getInt("engine.darkness-light-level", 7);
        return player.getLocation().getBlock().getLightLevel() <= threshold;
    }

    public static boolean isOceanBiome(Player player) {
        return OCEAN_BIOMES.contains(player.getLocation().getBlock().getBiome());
    }

    public static boolean isColdBiome(Player player) {
        return COLD_BIOMES.contains(player.getLocation().getBlock().getBiome());
    }

    /** Surface daylight for the dwarf hunger con: day + meaningful sky exposure. */
    public static boolean inSurfaceDaylight(Player player) {
        if (player.getWorld().getEnvironment() != World.Environment.NORMAL) return false;
        if (!isDay(player)) return false;
        return player.getLocation().getBlock().getLightFromSky() >= 12;
    }
}
