package games.brennan.dungeontrain.cheat;

import biomesoplenty.config.GenerationConfig;
import biomesoplenty.init.ModConfig;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.cheat.DtConfigIntegrity.Key;
import org.slf4j.Logger;
import tech.thatgravyboat.creeperoverhaul.common.config.SpawningConfig;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The spawn settings of the mods Dungeon Train ships with, held to their defaults as part of
 * {@link DtConfigIntegrity}: which mobs spawn, and how often, is part of the game DT is balanced around.
 *
 * <p>Two ways of reading, by how the mod loads its file:
 * <ul>
 *   <li>{@link #FILE_KEYS}: NeoForge configs, re-read live when the file changes, so the file is the
 *       truth and they join {@link DtConfigIntegrity}'s own file check.</li>
 *   <li>{@link #liveDeviations()}: Biomes O' Plenty and Creeper Overhaul load theirs once at launch, so
 *       like {@link PlayerMobConfigCheck} this reads the values in play. A hand edit counts once the game
 *       restarts, which is also when it starts to matter.</li>
 * </ul>
 *
 * <p>Only spawn settings are listed. The same files hold recipes, controls and visuals, which are the
 * player's own business.</p>
 */
final class ModSpawnConfigCheck {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String VANILLA_BACKPORT_FILE = "vanillabackport-common.toml";
    /** A SERVER config, so a world's {@code serverconfig/} folder can override it. */
    static final String LUMINOUS_FILE = "Luminous Monsters Configuration.toml";
    static final String DEEPER_DARKER_FILE = "deeperdarker-common.toml";
    static final String PIGLIN_PROLIFERATION_FILE = "piglinproliferation-common.toml";
    static final String BIOMES_O_PLENTY_FILE = "biomesoplenty/generation.toml";
    static final String CREEPER_OVERHAUL_FILE = "creeperoverhaul.jsonc";

    private static final String GARDEN = "The Garden Awakens.";
    private static final String SPRING = "Spring to Life.";
    private static final String MOUNTS = "Mounts of Mayhem.";
    private static final String ZOMBIFIED = "Vanilla Changes.Chance of zombified piglins spawning with ";

    /** Luminous Monsters' switches: the main one, then one per mob. */
    private static final List<String> LUMINOUS_SWITCHES = List.of(
        "Variant Spawns", "Miner Zombie Spawns", "Miner Skeleton Spawns", "Icy Zombie Spawns",
        "Icy Skeleton Spawns", "Swamp Zombie Spawns", "Swamp Skeleton Spawns", "Savanna Zombie Spawns",
        "Savanna Skeleton Spawns", "Dark Oak Zombie Spawns", "Dark Oak Skeleton Spawns",
        "Cherry Zombie Spawns", "Cherry Skeleton Spawns", "Hollow Skeleton Spawns",
        "Sunken Skeleton Spawns", "Crimson Walker Spawns", "Revenant Skeleton Spawns");

    /** Keys read from the file. The expected values are the mods' own defaults, pinned by a test against their jars. */
    static final List<Key> FILE_KEYS = Stream.concat(Stream.of(
            Key.flag(VANILLA_BACKPORT_FILE, GARDEN + "creaking", true),
            Key.flag(VANILLA_BACKPORT_FILE, GARDEN + "do_creaking_hearts_work_on_day", false),
            Key.flag(VANILLA_BACKPORT_FILE, SPRING + "farm_animal_variants", true),
            Key.flag(VANILLA_BACKPORT_FILE, SPRING + "camel_spawns", true),
            Key.number(VANILLA_BACKPORT_FILE, SPRING + "mob_variants_spawn_chance", 1.0, 0, 1),
            Key.flag(VANILLA_BACKPORT_FILE, MOUNTS + "has_parched_skeletons", true),
            Key.flag(VANILLA_BACKPORT_FILE, MOUNTS + "has_camel_husks", true),
            Key.flag(VANILLA_BACKPORT_FILE, MOUNTS + "has_nautilus", true),
            Key.flag(VANILLA_BACKPORT_FILE, MOUNTS + "has_zombie_horses", true),
            Key.number(VANILLA_BACKPORT_FILE, MOUNTS + "zombie_nautilus_spawn_chance", 0.5, 0, 1),
            Key.flag(VANILLA_BACKPORT_FILE, "Chaos Cubed.has_sulfur_cubes", true),

            Key.number(DEEPER_DARKER_FILE, "fakeVaseChance", 0.16, 0, 1),
            Key.number(DEEPER_DARKER_FILE, "stalkerSpawnChance", 0.3125, 0, 1),

            Key.number(PIGLIN_PROLIFERATION_FILE, "Vanilla Changes.Alchemist spawnrate weight in bastions",
                4, Integer.MIN_VALUE, Integer.MAX_VALUE),
            // The mod's defaults are floats widened to double, which is how the file spells them.
            Key.number(PIGLIN_PROLIFERATION_FILE, ZOMBIFIED + "crossbows", (double) 0.5F, 0, 9000),
            Key.number(PIGLIN_PROLIFERATION_FILE, ZOMBIFIED + "regular piglin clothing", (double) 0.9F, 0, 9000),
            Key.number(PIGLIN_PROLIFERATION_FILE, ZOMBIFIED + "brute clothing (including items)",
                (double) 0.015F, 0, 9000),
            Key.number(PIGLIN_PROLIFERATION_FILE, ZOMBIFIED + "alchemist clothing (including items)",
                (double) 0.1F, 0, 9000),
            // The trailing space is in the mod's own key.
            Key.number(PIGLIN_PROLIFERATION_FILE, ZOMBIFIED + "traveler clothing ", (double) 0.1F, 0, 9000)),
        LUMINOUS_SWITCHES.stream().map(name -> Key.flag(LUMINOUS_FILE, "Mob Parameters." + name, true))
    ).toList();

    /** Biomes O' Plenty's region weights, as spelled in its file. Read live; the reset writes these back. */
    static final List<Key> BIOMES_O_PLENTY_KEYS = List.of(
        weight("overworld.bop_primary_overworld_region_weight", 10),
        weight("overworld.bop_secondary_overworld_region_weight", 8),
        weight("overworld.bop_overworld_rare_region_weight", 2),
        weight("nether.bop_nether_region_weight", 13),
        weight("nether.bop_nether_rare_region_weight", 2));

    private static volatile boolean warned = false;

    private ModSpawnConfigCheck() {}

    private static Key weight(String path, int expected) {
        return Key.number(BIOMES_O_PLENTY_FILE, path, expected, 0, Integer.MAX_VALUE);
    }

    /** The mod a file belongs to, for the player's list of changes; empty for a file that is not one of these. */
    static String displayPrefix(String file) {
        return switch (file) {
            case VANILLA_BACKPORT_FILE -> "vanillabackport: ";
            case LUMINOUS_FILE -> "luminous_monsters: ";
            case DEEPER_DARKER_FILE -> "deeperdarker: ";
            case PIGLIN_PROLIFERATION_FILE -> "piglinproliferation: ";
            case BIOMES_O_PLENTY_FILE -> "biomesoplenty: ";
            default -> "";
        };
    }

    /** Deviations in the settings that are read live. Each mod fails open on its own, logged once. */
    static List<String> liveDeviations() {
        List<String> found = new ArrayList<>();
        try {
            found.addAll(biomesOPlentyDeviations(biomesOPlentyWeights()));
        } catch (Throwable t) {
            warnOnce("Biomes O' Plenty", t);
        }
        try {
            found.addAll(creeperOverhaulDeviations(creeperOverhaulSwitches()));
        } catch (Throwable t) {
            warnOnce("Creeper Overhaul", t);
        }
        return List.copyOf(found);
    }

    private static void warnOnce(String mod, Throwable t) {
        if (warned) return;
        warned = true;
        LOGGER.warn("[DungeonTrain] Could not read {}'s spawn settings ({}) — not checking them", mod, t.toString());
    }

    /** Pure, for tests: the region weights that differ. */
    static List<String> biomesOPlentyDeviations(Map<String, Object> weights) {
        return BIOMES_O_PLENTY_KEYS.stream()
            .filter(key -> DtConfigIntegrity.deviates(key, weights.get(key.path())))
            .map(key -> DtConfigIntegrity.describe(key, weights.get(key.path())))
            .toList();
    }

    /** Pure, for tests: every Creeper Overhaul switch ships on, so any that is off is a change. */
    static List<String> creeperOverhaulDeviations(Map<String, Boolean> switches) {
        return switches.entrySet().stream()
            .filter(e -> !e.getValue())
            .map(e -> "creeperoverhaul: spawning." + e.getKey() + "=false (expected true)")
            .toList();
    }

    /** Empty while Biomes O' Plenty has not loaded its config: unknown reads as unchanged. */
    private static Map<String, Object> biomesOPlentyWeights() {
        GenerationConfig config = ModConfig.generation;
        if (config == null) return Map.of();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("overworld.bop_primary_overworld_region_weight", config.bopPrimaryOverworldRegionWeight);
        m.put("overworld.bop_secondary_overworld_region_weight", config.bopSecondaryOverworldRegionWeight);
        m.put("overworld.bop_overworld_rare_region_weight", config.bopOverworldRareRegionWeight);
        m.put("nether.bop_nether_region_weight", config.bopNetherRegionWeight);
        m.put("nether.bop_nether_rare_region_weight", config.bopNetherRareRegionWeight);
        return m;
    }

    static Map<String, Boolean> creeperOverhaulSwitches() {
        Map<String, Boolean> m = new LinkedHashMap<>();
        m.put("allowSpawning", SpawningConfig.allowSpawning);
        m.put("allowJungleCreeperSpawning", SpawningConfig.allowJungleCreeperSpawning);
        m.put("allowBambooCreeperSpawning", SpawningConfig.allowBambooCreeperSpawning);
        m.put("allowDesertCreeperSpawning", SpawningConfig.allowDesertCreeperSpawning);
        m.put("allowBadlandsCreeperSpawning", SpawningConfig.allowBadlandsCreeperSpawning);
        m.put("allowHillsCreeperSpawning", SpawningConfig.allowHillsCreeperSpawning);
        m.put("allowSavannahCreeperSpawning", SpawningConfig.allowSavannahCreeperSpawning);
        m.put("allowMushroomCreeperSpawning", SpawningConfig.allowMushroomCreeperSpawning);
        m.put("allowSwampCreeperSpawning", SpawningConfig.allowSwampCreeperSpawning);
        m.put("allowDripstoneCreeperSpawning", SpawningConfig.allowDripstoneCreeperSpawning);
        m.put("allowCaveCreeperSpawning", SpawningConfig.allowCaveCreeperSpawning);
        m.put("allowDarkOakCreeperSpawning", SpawningConfig.allowDarkOakCreeperSpawning);
        m.put("allowSpruceCreeperSpawning", SpawningConfig.allowSpruceCreeperSpawning);
        m.put("allowBeachCreeperSpawning", SpawningConfig.allowBeachCreeperSpawning);
        m.put("allowSnowyCreeperSpawning", SpawningConfig.allowSnowyCreeperSpawning);
        m.put("allowOceanCreeperSpawning", SpawningConfig.allowOceanCreeperSpawning);
        m.put("allowBirchCreeperSpawning", SpawningConfig.allowBirchCreeperSpawning);
        return m;
    }
}
