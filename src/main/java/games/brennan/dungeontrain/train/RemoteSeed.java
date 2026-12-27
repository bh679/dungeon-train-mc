package games.brennan.dungeontrain.train;

/**
 * Pure rules for restarting a train next to a player who is on its line but too far from every
 * group it has for the remote catch-up to reach ({@link TrainCarriageAppender#REMOTE_CATCH_UP_MAX_GROUPS}).
 *
 * <p>Without this the train never comes back for that player: the culled train keeps moving +X
 * along its line, so the gap only grows. The seed is one new group of the SAME train, at the
 * player's own carriage index and on the same line (placed from the train's line fix), so every
 * pIdx-keyed system stays consistent and the existing remote catch-up rebuilds the train around
 * the player from the next tick. The far groups are left as they are, in Sable holding.</p>
 */
final class RemoteSeed {

    /** How long a player must stay on the line and past the cap before the train restarts by them (5 s). */
    static final int SEED_DELAY_TICKS = 100;

    /** Least gap between two restarts of one train, so a spawn that is still surfacing is not doubled. */
    static final int SEED_COOLDOWN_TICKS = 200;

    /** A sighting older than this is a new episode: the player left the line (or the cap) in between. */
    static final int SIGHTING_GAP_TICKS = 20;

    private RemoteSeed() {}

    /** When a player was first and last seen far from the train, in one unbroken episode. */
    record Sighting(long firstTick, long lastTick) {}

    /** The sighting after seeing the player far again at {@code now}; a stale one starts over. */
    static Sighting observe(Sighting prev, long now) {
        if (prev == null || now - prev.lastTick() > SIGHTING_GAP_TICKS || now < prev.lastTick()) {
            return new Sighting(now, now);
        }
        return new Sighting(prev.firstTick(), now);
    }

    /** Whether the player has been far for long enough to restart the train next to them. */
    static boolean isDue(Sighting sighting, long now) {
        return sighting != null && now - sighting.firstTick() >= SEED_DELAY_TICKS;
    }

    /** Whether the train's last restart is far enough back for another (a reload resets the clock). */
    static boolean cooldownElapsed(Long lastSeedTick, long now) {
        return lastSeedTick == null || now < lastSeedTick || now - lastSeedTick >= SEED_COOLDOWN_TICKS;
    }

    /**
     * The anchor of the group carriage {@code estPIdx} belongs to, on the lattice of
     * {@code refAnchor} (every anchor of a train is {@code refAnchor + k × groupSize}).
     */
    static int seedAnchor(int estPIdx, int refAnchor, int groupSize) {
        if (groupSize <= 0) throw new IllegalArgumentException("groupSize must be > 0, got " + groupSize);
        return refAnchor + Math.floorDiv(estPIdx - refAnchor, groupSize) * groupSize;
    }

    /**
     * World X of {@code seedAnchor}'s back-pad face, given the reference group's back-pad face
     * now. Each group is {@code subLevelStride} long and every seam sits at {@code seamGap}, the
     * same stride {@link TrainCarriageAppender#estimatePIdx} reads the player's index with.
     */
    static double originX(double refMinXNow, int refAnchor, int seedAnchor, int groupSize,
                          int subLevelStride, double seamGap) {
        if (groupSize <= 0) throw new IllegalArgumentException("groupSize must be > 0, got " + groupSize);
        if ((seedAnchor - refAnchor) % groupSize != 0) {
            throw new IllegalArgumentException("seedAnchor " + seedAnchor + " is off the lattice of " + refAnchor);
        }
        long groups = (seedAnchor - refAnchor) / groupSize;
        return refMinXNow + groups * (subLevelStride + seamGap);
    }
}
