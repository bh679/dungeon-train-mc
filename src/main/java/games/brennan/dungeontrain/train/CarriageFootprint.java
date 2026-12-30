package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.ship.ManagedShip;
import net.minecraft.world.phys.AABB;
import org.joml.primitives.AABBdc;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Computes the world-space AABB of a train — the union of every carriage
 * sub-level's individual AABB.
 *
 * <p>With the per-carriage architecture each carriage is its own Sable
 * sub-level whose {@link ManagedShip#worldAABB()} is bounded by that one
 * carriage's footprint. Unioning across the train carriages gives a
 * tight per-train AABB that grows linearly with carriage count and never
 * carries phantom-claimed-chunk territory.</p>
 */
public final class CarriageFootprint {

    private CarriageFootprint() {}

    /**
     * Union of world-space AABBs across every carriage in {@code train}.
     * Returns an empty AABB at world origin when the train is empty.
     *
     * <p>Sable may briefly return zero-bounds AABB on a freshly-assembled
     * sub-level (before its first physics tick has run) — that's a mild
     * underestimate; not a correctness issue for the kill-ahead caller
     * because it only fires for trains that have been moving for at least
     * one tick.</p>
     */
    public static AABB activeWorldAABB(List<Trains.Carriage> train) {
        if (train.isEmpty()) {
            return new AABB(0, 0, 0, 0, 0, 0);
        }

        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double minZ = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        double maxZ = Double.NEGATIVE_INFINITY;

        for (Trains.Carriage c : train) {
            AABBdc aabb = c.ship().worldAABB();
            if (aabb.minX() < minX) minX = aabb.minX();
            if (aabb.minY() < minY) minY = aabb.minY();
            if (aabb.minZ() < minZ) minZ = aabb.minZ();
            if (aabb.maxX() > maxX) maxX = aabb.maxX();
            if (aabb.maxY() > maxY) maxY = aabb.maxY();
            if (aabb.maxZ() > maxZ) maxZ = aabb.maxZ();
        }

        if (minX > maxX || minY > maxY || minZ > maxZ) {
            // Defensive: if every sub-level returned zero-bounds AABB
            // (pre-first-tick), fall back to a degenerate AABB at origin
            // rather than NEGATIVE_INFINITY garbage values.
            return new AABB(0, 0, 0, 0, 0, 0);
        }
        return new AABB(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /**
     * {@code train} split into unbroken runs of groups, lowest carriage index first. A run breaks
     * where at least {@link #RUN_BREAK_MISSING_GROUPS} groups in a row are missing. One missing
     * group is not a break: a group can drop out of Sable's list for a tick while it is still
     * there, and whatever stands on it must not be read as standing on open track. Normally there is one
     * run; there are two or more when players stand far apart on one train (each holds their own
     * window and the groups between are held, not loaded) or after the train was restarted beside
     * a far player.
     */
    static final int RUN_BREAK_MISSING_GROUPS = 2;

    public static List<List<Trains.Carriage>> runs(List<Trains.Carriage> train) {
        if (train.isEmpty()) return List.of();
        List<Trains.Carriage> sorted = new ArrayList<>(train);
        sorted.sort(Comparator.comparingInt(c -> c.provider().getPIdx()));
        List<Integer> anchors = new ArrayList<>(sorted.size());
        for (Trains.Carriage c : sorted) anchors.add(c.provider().getPIdx());
        int groupSize = sorted.get(0).provider().getGroupSize();
        List<List<Trains.Carriage>> out = new ArrayList<>();
        int from = 0;
        for (int end : runEnds(anchors, groupSize, RUN_BREAK_MISSING_GROUPS)) {
            out.add(List.copyOf(sorted.subList(from, end)));
            from = end;
        }
        return out;
    }

    /**
     * Pure core of {@link #runs}: for anchors sorted ascending, the exclusive end index of each
     * run. A run ends where {@code minMissingGroups} or more anchors in a row are absent. Two
     * groups at one anchor (a duplicate) stay in one run.
     */
    static List<Integer> runEnds(List<Integer> sortedAnchors, int groupSize, int minMissingGroups) {
        List<Integer> ends = new ArrayList<>();
        long stride = Math.max(1, groupSize);
        long breakAt = stride * (Math.max(1, minMissingGroups) + 1L);
        for (int i = 1; i < sortedAnchors.size(); i++) {
            if ((long) sortedAnchors.get(i) - sortedAnchors.get(i - 1) >= breakAt) ends.add(i);
        }
        if (!sortedAnchors.isEmpty()) ends.add(sortedAnchors.size());
        return ends;
    }
}
