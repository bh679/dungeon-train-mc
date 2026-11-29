package games.brennan.dungeontrain.perks;

/**
 * How a star's unlock levels and points split for drawing, in the perks menu and on the in-world
 * Engine Star alike. A loop holds {@link #LOOP} levels, each a fifth of the ring. Every full five before
 * the last becomes a moon round the outside, and the ring shows what is left (1 to 5 levels). Points
 * fill the moons first, in order, then the ring.
 *
 * @param moons    full fives drawn as moons
 * @param ringLevels levels on the ring, 0 only when the perk has no level
 * @param ringPoints points in the ring's levels
 * @param points   all points in the perk, clamped to {@code 0..level}
 */
public record PerkRing(int moons, int ringLevels, int ringPoints, int points) {

    /** Levels in one loop of the ring, and in one moon. */
    public static final int LOOP = 5;

    public static PerkRing of(int level, int points) {
        if (level <= 0) return new PerkRing(0, 0, 0, 0);
        int p = Math.max(0, Math.min(level, points));
        int moons = (level - 1) / LOOP;
        int ringLevels = level - LOOP * moons;
        return new PerkRing(moons, ringLevels, Math.max(0, p - LOOP * moons), p);
    }

    /** Points in moon {@code j}'s five, 0 to {@link #LOOP}. */
    public int moonFill(int j) {
        return Math.max(0, Math.min(LOOP, points - LOOP * j));
    }
}
