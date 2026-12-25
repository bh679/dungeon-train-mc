package games.brennan.dungeontrain.compat.vista;

import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;

import java.util.function.LongPredicate;

/**
 * The pure arithmetic behind {@code GazeRedirectNoSyncLoadMixin}: how far a ray travels before it
 * enters a chunk that is not loaded. Reads no world, so it can never load a chunk itself.
 */
public final class LoadedRaySpan {

    /** Blocks per chunk side. */
    private static final double CHUNK = 16.0;

    /**
     * Kept back from the border of an unloaded chunk, so the shortened ray's last block is still
     * inside the loaded one (vanilla's block walk nudges its end point slightly outward).
     */
    static final double BORDER_MARGIN = 0.01;

    private LoadedRaySpan() {}

    /**
     * Length of the ray {@code origin + dir * t}, {@code t} in {@code [0, range]}, that stays inside
     * loaded chunks. {@code dx}/{@code dz} are the horizontal parts of the ray's direction, in the
     * same units as {@code range} (height never changes which chunk a point is in).
     *
     * @return {@code range} when every chunk on the way is loaded, {@code 0} when the origin's own
     *     chunk is not, otherwise the distance to just short of the first unloaded chunk
     */
    public static double loadedLength(double ox, double oz, double dx, double dz, double range,
                                      LongPredicate chunkLoaded) {
        int cx = Mth.floor(ox / CHUNK);
        int cz = Mth.floor(oz / CHUNK);
        if (!chunkLoaded.test(ChunkPos.asLong(cx, cz))) {
            return 0.0;
        }
        if (!(range > 0.0)) {
            return range;
        }
        final int stepX = dx > 0.0 ? 1 : -1;
        final int stepZ = dz > 0.0 ? 1 : -1;
        double nextX = firstCrossing(ox, dx, cx);
        double nextZ = firstCrossing(oz, dz, cz);
        final double perChunkX = dx == 0.0 ? Double.POSITIVE_INFINITY : CHUNK / Math.abs(dx);
        final double perChunkZ = dz == 0.0 ? Double.POSITIVE_INFINITY : CHUNK / Math.abs(dz);

        while (true) {
            final double t = Math.min(nextX, nextZ);
            if (!(t < range)) {
                return range;
            }
            // A ray through a chunk corner steps X first, then Z at the same distance, so the
            // chunk beside the corner is checked too.
            if (nextX <= nextZ) {
                cx += stepX;
                nextX += perChunkX;
            } else {
                cz += stepZ;
                nextZ += perChunkZ;
            }
            if (!chunkLoaded.test(ChunkPos.asLong(cx, cz))) {
                return Math.max(0.0, t - BORDER_MARGIN);
            }
        }
    }

    /** Distance along the ray to the first chunk border on one axis; infinite when it never crosses. */
    private static double firstCrossing(double origin, double direction, int chunk) {
        if (direction == 0.0 || Double.isNaN(direction)) {
            return Double.POSITIVE_INFINITY;
        }
        final double border = (direction > 0.0 ? chunk + 1 : chunk) * CHUNK;
        return (border - origin) / direction;
    }
}
