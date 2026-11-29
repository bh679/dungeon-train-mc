package games.brennan.dungeontrain.perks;

/**
 * How a star's unlock levels and points split for drawing, in the perks menu and on the in-world
 * Engine Star alike. A loop holds {@link #LOOP} levels, each a fifth of the ring. Every full five before
 * the last becomes a moon round the outside, and the ring shows what is left (1 to 5 levels). Up to
 * {@link #MOONS_PER_BIG} moons show; past that every ten of them before the last ten become one big moon
 * ({@link #BIG} levels), so there are 1 to 10 small moons once any big one shows. Points fill the big
 * moons first, then the small ones, then the ring.
 *
 * @param bigMoons   full fifties drawn as big moons
 * @param moons      full fives after them drawn as small moons
 * @param ringLevels levels on the ring, 0 only when the perk has no level
 * @param ringPoints points in the ring's levels
 * @param points     all points in the perk, clamped to {@code 0..level}
 */
public record PerkRing(int bigMoons, int moons, int ringLevels, int ringPoints, int points) {

    /** Levels in one loop of the ring, and in one moon. */
    public static final int LOOP = 5;
    /** Small moons that merge into one big moon, the most that show at once. */
    public static final int MOONS_PER_BIG = 10;
    /** Levels in one big moon. */
    public static final int BIG = LOOP * MOONS_PER_BIG;

    public static PerkRing of(int level, int points) {
        if (level <= 0) return new PerkRing(0, 0, 0, 0, 0);
        int p = Math.max(0, Math.min(level, points));
        int fives = (level - 1) / LOOP;
        int big = fives == 0 ? 0 : (fives - 1) / MOONS_PER_BIG;
        int moons = fives - MOONS_PER_BIG * big;
        int ringLevels = level - LOOP * fives;
        return new PerkRing(big, moons, ringLevels, Math.max(0, p - LOOP * fives), p);
    }

    /** Points in big moon {@code j}'s fifty, 0 to {@link #BIG}. */
    public int bigFill(int j) {
        return Math.max(0, Math.min(BIG, points - BIG * j));
    }

    /** Points in small moon {@code j}'s five, 0 to {@link #LOOP}. */
    public int moonFill(int j) {
        return Math.max(0, Math.min(LOOP, points - BIG * bigMoons - LOOP * j));
    }
}
