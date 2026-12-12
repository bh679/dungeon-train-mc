package games.brennan.dungeontrain.util;

import net.minecraft.server.MinecraftServer;

/**
 * One id for a save: opaque, stable for the world, the same on every relay call that names it (an inventory
 * restore's claim, a hack report's context). 16 lowercase hex from the seed and the level name.
 */
public final class WorldIds {

    private WorldIds() {}

    /** {@code server}'s world id. */
    public static String of(MinecraftServer server) {
        long seed = server.getWorldData().worldGenOptions().seed();
        String level = server.getWorldData().getLevelName();
        return of(seed, level);
    }

    /** The world id for {@code seed} and {@code levelName}. Pure. */
    public static String of(long seed, String levelName) {
        long h = seed * 31 + (levelName == null ? 0 : levelName.hashCode());
        return String.format("%016x", h);
    }
}
