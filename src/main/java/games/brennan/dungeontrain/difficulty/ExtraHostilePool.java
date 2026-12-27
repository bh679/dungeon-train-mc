package games.brennan.dungeontrain.difficulty;

import net.minecraft.util.RandomSource;

import java.util.List;

/**
 * Which mob a room without hostiles may get as its extra ({@code train/ExtraHostileSpawner}). Only mobs with ordinary
 * drops (bones, rotten flesh, string, gunpowder): nothing that carries a totem, a shell, a rod or gems, and nothing
 * that belongs to the Nether, the End or the Deeper Dark. A family is picked by weight, then any of its kinds with
 * equal chance. Every kind is in the pool at every level; the spawn level only sets gear and buffs.
 */
public final class ExtraHostilePool {

    /** The only extra at spawn level 0. */
    public static final String SLIME = "minecraft:slime";

    /** Mobs sharing one {@code weight} between them. */
    public record Family(String name, int weight, List<String> kinds) {
        public Family {
            kinds = List.copyOf(kinds);
        }
    }

    static final List<Family> FAMILIES = List.of(
            new Family("zombies", 80, List.of(
                    "minecraft:zombie",
                    "minecraft:husk",
                    "minecraft:zombie_villager",
                    "luminous_monsters:miner_zombie",
                    "luminous_monsters:cherry_zombie",
                    "luminous_monsters:dark_oak_zombie",
                    "luminous_monsters:swamp_zombie",
                    "luminous_monsters:savanna_zombie",
                    "luminous_monsters:icy_zombie")),
            new Family("skeletons", 13, List.of(
                    "minecraft:skeleton",
                    "minecraft:bogged",
                    "minecraft:stray",
                    "betternether:jungle_skeleton",
                    "luminous_monsters:miner_skeleton",
                    "luminous_monsters:cherry_skeleton",
                    "luminous_monsters:dark_oak_skeleton",
                    "luminous_monsters:swamp_skeleton",
                    "luminous_monsters:savanna_skeleton",
                    "luminous_monsters:hollow_skeleton",
                    "luminous_monsters:icy_skeleton",
                    "luminous_monsters:revenant_skeleton")),
            new Family("spiders", 5, List.of(
                    "minecraft:spider",
                    "minecraft:cave_spider")),
            new Family("creepers", 2, List.of(
                    "minecraft:creeper",
                    "creeperoverhaul:bamboo_creeper",
                    "creeperoverhaul:mushroom_creeper",
                    "creeperoverhaul:savannah_creeper",
                    "creeperoverhaul:snowy_creeper",
                    "creeperoverhaul:dripstone_creeper",
                    "creeperoverhaul:hills_creeper",
                    "creeperoverhaul:birch_creeper",
                    "creeperoverhaul:jungle_creeper",
                    "creeperoverhaul:spruce_creeper",
                    "creeperoverhaul:swamp_creeper",
                    "creeperoverhaul:desert_creeper",
                    "creeperoverhaul:dark_oak_creeper",
                    "creeperoverhaul:badlands_creeper")));

    private static final int TOTAL_WEIGHT = FAMILIES.stream().mapToInt(Family::weight).sum();

    private ExtraHostilePool() {}

    /** The entity id of the extra mob at {@code spawnLevel}. */
    public static String pick(int spawnLevel, RandomSource rng) {
        if (spawnLevel <= 0) return SLIME;
        List<String> kinds = familyAt(rng.nextInt(TOTAL_WEIGHT)).kinds();
        return kinds.get(rng.nextInt(kinds.size()));
    }

    /** The family owning {@code roll} in {@code [0, total weight)}. */
    static Family familyAt(int roll) {
        int left = roll;
        for (Family family : FAMILIES) {
            if (left < family.weight()) return family;
            left -= family.weight();
        }
        throw new IllegalArgumentException("roll " + roll + " is outside the pool's weight " + TOTAL_WEIGHT);
    }
}
