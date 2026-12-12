package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * An Engine Star mined out from under its constellation: the cluster falls apart. Its paths snap first,
 * then each star, after a short delay of its own, drops to the floor with a little sideways drift and
 * fades; The Engine goes last. Pure maths on a scene, unit-tested; {@link EngineStarCollapseClient} keeps
 * the live ones and the renderer draws what {@link #fall} gives it.
 */
public final class EngineStarCollapse {

    /** The whole fall, seconds: after this nothing is left to draw. */
    static final double DURATION = 2.0;
    /** The paths are gone this long after the break, seconds, so the shape breaks before it falls. */
    static final double PATHS_SNAP = 0.3;
    /** Each star waits up to this long before it drops, seconds. */
    static final double MAX_DELAY = 0.35;
    /** The Engine waits this long, after every other star. */
    static final double ROOT_DELAY = MAX_DELAY + 0.1;
    /** Down, blocks per second squared. */
    static final double GRAVITY = 9.0;
    /** Sideways drift, blocks per second, at most. */
    static final double DRIFT = 0.35;
    /** The stars fade out over this last share of the fall. */
    static final double FADE_FROM = 0.45;
    /** Stars land this far above the carpet's floor. */
    static final double FLOOR_LIFT = 0.05;

    private EngineStarCollapse() {}

    /** Before this star starts to drop, seconds: 0 to {@link #MAX_DELAY} by its id, The Engine last. */
    static double delay(String perkId) {
        if (PerkTree.ROOT.equals(perkId)) return ROOT_DELAY;
        return unit(perkId, 0x9E37) * MAX_DELAY;
    }

    /** Where a star that started at {@code start} is {@code age} seconds into the fall, never under {@code floorY}. */
    static Vec3 position(String perkId, Vec3 start, double age, double floorY) {
        double t = Math.max(0, age - delay(perkId));
        double angle = unit(perkId, 0x51ED) * Math.PI * 2.0;
        double drift = DRIFT * (0.4 + 0.6 * unit(perkId, 0x2C1B)) * t;
        double y = Math.max(Math.min(start.y, floorY + FLOOR_LIFT), start.y - 0.5 * GRAVITY * t * t);
        return new Vec3(start.x + Math.cos(angle) * drift, y, start.z + Math.sin(angle) * drift);
    }

    /** The stars' alpha multiplier {@code age} seconds in: whole, then down to nothing at {@link #DURATION}. */
    static double starAlpha(double age) {
        double u = age / DURATION;
        if (u <= FADE_FROM) return 1.0;
        return u >= 1.0 ? 0.0 : 1.0 - (u - FADE_FROM) / (1.0 - FADE_FROM);
    }

    /** The paths' alpha multiplier: gone by {@link #PATHS_SNAP}. */
    static double pathAlpha(double age) {
        return age >= PATHS_SNAP ? 0.0 : 1.0 - age / PATHS_SNAP;
    }

    static boolean done(double age) {
        return age >= DURATION;
    }

    /**
     * {@code scene} {@code age} seconds into its fall: every star moved, no class names. The floor is the
     * carpet's, a standing eye height under The Engine's start (carriages don't roll).
     */
    static EngineStarScene fall(EngineStarScene scene, double age) {
        double floorY = scene.centre().y - EngineStarScene.EYE;
        Map<String, Vec3> stars = new HashMap<>();
        for (Map.Entry<String, Vec3> e : scene.stars().entrySet()) {
            stars.put(e.getKey(), position(e.getKey(), e.getValue(), age, floorY));
        }
        // the line up from the window went with the window
        return new EngineStarScene(scene.block(), Map.copyOf(stars), Map.of(), null, null, EngineStarRise.SETTLED);
    }

    /** 0..1 from {@code id} and {@code salt}, the same every frame. */
    private static double unit(String id, int salt) {
        int h = id.hashCode() * 0x9E3779B1 ^ salt * 0x85EBCA6B;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 13;
        return (h & 0xFFFFFF) / (double) 0x1000000;
    }
}
