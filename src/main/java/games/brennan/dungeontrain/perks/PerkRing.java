package games.brennan.dungeontrain.perks;

/**
 * How a star's unlock levels and points split for drawing, in the perks menu and on the in-world
 * Engine Star alike. Points read like an odometer: the ring shows the five being filled now (points
 * mod {@link #LOOP}), every completed five is a full moon round the outside, and every completed fifty
 * ({@link #BIG}) is a full big moon (a star), when the moons start again. Moons and stars are only ever
 * full or empty, so {@code BIG * bigFull + LOOP * moonsFull + ringPoints} is always the points.
 *
 * <p>The slots follow the unlock level: one star per fifty before the last ten fives, the small moons
 * for the fives after them (more while an earlier fifty is still filling), and a ring of five while a
 * five is filling, or of the last 1 to 5 levels once the points reach them.
 *
 * @param bigMoons   star slots: fifties before the last ten fives
 * @param moons      small moon slots
 * @param ringLevels levels on the ring, 0 only when the perk has no level
 * @param ringPoints points in the ring's five
 * @param points     all points in the perk, clamped to {@code 0..level}
 * @param bigFull    stars full: completed fifties
 * @param moonsFull  small moons full: completed fives in the fifty being filled
 */
public record PerkRing(int bigMoons, int moons, int ringLevels, int ringPoints, int points, int bigFull, int moonsFull) {

    /** Levels in one loop of the ring, and in one moon. */
    public static final int LOOP = 5;
    /** Small moons that merge into one big moon, the most that show at once. */
    public static final int MOONS_PER_BIG = 10;
    /** Levels in one big moon. */
    public static final int BIG = LOOP * MOONS_PER_BIG;

    public static PerkRing of(int level, int points) {
        if (level <= 0) return new PerkRing(0, 0, 0, 0, 0, 0, 0);
        int p = Math.max(0, Math.min(level, points));
        int fives = (level - 1) / LOOP;
        int big = fives == 0 ? 0 : (fives - 1) / MOONS_PER_BIG;
        int done = Math.min(p / LOOP, fives);
        int bigFull = Math.min(big, done / MOONS_PER_BIG);
        int moonsFull = done - MOONS_PER_BIG * bigFull;
        int moons = Math.max(fives - MOONS_PER_BIG * big, moonsFull);
        int ringLevels = Math.min(LOOP, level - LOOP * done);
        return new PerkRing(big, moons, ringLevels, p - LOOP * done, p, bigFull, moonsFull);
    }

    /**
     * The unlock screen's split: unlock levels only, no points. Every five before the last is a moon (a
     * star per fifty as in {@link #of}), and the ring holds the last 1 to 5 levels, so level 6 is one moon
     * and one segment and level 10 one moon and five.
     */
    public static PerkRing ofUnlocks(int level) {
        if (level <= 0) return new PerkRing(0, 0, 0, 0, 0, 0, 0);
        int fives = (level - 1) / LOOP;
        int big = fives == 0 ? 0 : (fives - 1) / MOONS_PER_BIG;
        return new PerkRing(big, fives - MOONS_PER_BIG * big, level - LOOP * fives, 0, 0, 0, 0);
    }

    /** Points in star {@code j}: its whole fifty once full, else 0. */
    public int bigFill(int j) {
        return j < bigFull ? BIG : 0;
    }

    /** Points in small moon {@code j}: its whole five once full, else 0. */
    public int moonFill(int j) {
        return j < moonsFull ? LOOP : 0;
    }
}
