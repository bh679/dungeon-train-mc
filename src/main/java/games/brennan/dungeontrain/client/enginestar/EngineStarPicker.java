package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.Set;

/**
 * The star under the crosshair: the one whose direction from the eye is closest to the look direction,
 * within an angle that grows with the star's size and shrinks with distance. Pure; works on the same world
 * positions the renderer draws ({@link EngineStarScene}), never on a world clip's hit point.
 */
public final class EngineStarPicker {

    /** A star this close to the eye is the one you stand in: never picked. */
    static final double TOO_CLOSE = 0.3;
    /** Aim slack beyond the star's own radius, blocks at the star. */
    static final double SLACK = 0.06;

    private EngineStarPicker() {}

    /**
     * @param radius blocks, each star's drawn core radius
     * @return the picked star's id, or null
     */
    public static String pick(Vec3 eye, Vec3 look, Map<String, Vec3> stars, Set<String> pickable,
                              java.util.function.ToDoubleFunction<String> radius) {
        Vec3 dir = look.normalize();
        String best = null;
        double bestScore = Double.MAX_VALUE;
        for (Map.Entry<String, Vec3> e : stars.entrySet()) {
            if (!pickable.contains(e.getKey())) continue;
            Vec3 to = e.getValue().subtract(eye);
            double dist = to.length();
            if (dist < TOO_CLOSE) continue;
            double along = to.dot(dir);
            if (along <= 0) continue;
            double off = to.subtract(dir.scale(along)).length();
            double reach = radius.applyAsDouble(e.getKey()) + SLACK;
            if (off > reach) continue;
            double score = off / reach;
            if (score < bestScore) {
                bestScore = score;
                best = e.getKey();
            }
        }
        return best;
    }
}
