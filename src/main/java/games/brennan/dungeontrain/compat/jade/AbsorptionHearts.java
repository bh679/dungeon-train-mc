package games.brennan.dungeontrain.compat.jade;

/**
 * How a tooltip shows an amount of absorption: as gold hearts, or as one gold heart and a number.
 * Amounts round up to the next half heart, as on the player's own health bar. Free of Jade classes,
 * so the tests can load it.
 *
 * @param points absorption in health points (two to a heart), rounded up
 * @param asNumber draw one heart and {@link #points} instead of every heart
 */
record AbsorptionHearts(int points, boolean asNumber) {

    /** More gold hearts than this and the tooltip shows a number, so it stays narrow. */
    static final int MAX_HEARTS = 10;

    /** @param healthAsNumber whether the mob's own health is shown as a number */
    static AbsorptionHearts of(float absorption, boolean healthAsNumber) {
        int points = absorption > 0 ? (int) Math.ceil(absorption) : 0;
        return new AbsorptionHearts(points, healthAsNumber || heartsFor(points) > MAX_HEARTS);
    }

    boolean isEmpty() {
        return points <= 0;
    }

    /** Hearts to draw, a half heart counting as one. */
    int hearts() {
        return asNumber ? 1 : heartsFor(points);
    }

    /** Whether the heart at {@code index} is a half heart. */
    boolean isHalf(int index) {
        return !asNumber && index * 2 + 1 == points;
    }

    private static int heartsFor(int points) {
        return (points + 1) / 2;
    }
}
