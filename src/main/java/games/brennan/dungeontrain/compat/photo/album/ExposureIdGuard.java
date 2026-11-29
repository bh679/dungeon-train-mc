package games.brennan.dungeontrain.compat.photo.album;

import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.slf4j.Logger;

import java.util.function.Predicate;

/**
 * Keeps new photo ids clear of the pictures a world already holds.
 *
 * <p>Exposure names a shot after its taker and the world's game time. A carried photo keeps its id
 * into the next world ({@link CarriedPhotos}), and a world woken from a nap starts its clock again,
 * so a later shot could be given the carried photo's id and overwrite its picture. When the id Exposure
 * made is already held, a {@code _dt<n>} suffix is added until it is free.</p>
 */
public final class ExposureIdGuard {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Beyond this many tries the id is returned as Exposure made it. */
    static final int MAX_TRIES = 64;

    private ExposureIdGuard() {}

    /** {@code id}, or a suffixed copy when {@code entity}'s server already holds a picture under it. */
    public static String unique(Entity entity, String id) {
        if (id == null || id.isEmpty() || entity == null) return id;
        if (!(entity.level() instanceof ServerLevel level)) return id;
        MinecraftServer server = level.getServer();
        try {
            String unique = unique(id, candidate -> CarriedPhotos.stored(server, candidate) != null);
            if (!unique.equals(id)) LOGGER.info("[DungeonTrain] Photo id {} already held in this world, using {}", id, unique);
            return unique;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Photo id {} not checked: {}", id, e.toString());
            return id;
        }
    }

    /** {@code id} when {@code held} says it is free, else the first free {@code id_dt<n>}. */
    static String unique(String id, Predicate<String> held) {
        if (!held.test(id)) return id;
        for (int n = 1; n <= MAX_TRIES; n++) {
            String candidate = id + "_dt" + n;
            if (!held.test(candidate)) return candidate;
        }
        return id;
    }
}
