package games.brennan.dungeontrain.client;

/**
 * Whether a minimap mod's move of the status-effect icons should be ignored: only when it would push an
 * icon off the left of the screen and the icons' normal spot, top right, is clear of the map. Pure; all
 * figures are GUI pixels. Used by {@code mixin.client.journeymap.JmEffectIconsMixin}.
 */
public final class EffectIconRow {

    /** Vanilla's step from one icon to the next, along the row and in from the screen's right edge. */
    static final int STEP = 25;
    /** Vanilla's step from the good effects' row down to the bad effects' row. */
    static final int ROW_STEP = 26;
    /** Vanilla's icon box. */
    static final int ICON = 24;
    /** Vanilla draws the first row this far down. */
    static final int TOP = 1;

    /** A rectangle, {@code right} and {@code bottom} exclusive. */
    public record Area(float left, float top, float right, float bottom) {
        boolean overlaps(Area o) {
            return left < o.right && o.left < right && top < o.bottom && o.top < bottom;
        }

        Area moved(float dx, float dy) {
            return new Area(left + dx, top + dy, right + dx, bottom + dy);
        }
    }

    private EffectIconRow() {}

    /**
     * Where vanilla draws the icons: good effects in the first row, bad ones in the second, both growing
     * left from the screen's right edge. {@code vertical} is JourneyMap's layout: a column for each, growing down.
     */
    public static Area normal(int guiWidth, int good, int bad, boolean vertical) {
        int along = Math.max(good, bad);
        int across = bad > 0 ? 2 : 1;
        int right = guiWidth - 1;
        if (vertical) {
            int left = right - ICON - (across - 1) * ROW_STEP;
            return new Area(left, TOP, right, TOP + ICON + (along - 1) * STEP);
        }
        int left = right - ICON - (along - 1) * STEP;
        return new Area(left, TOP, right, TOP + ICON + (across - 1) * ROW_STEP);
    }

    /**
     * @param normal the icons' normal spot ({@link #normal}), before either shift
     * @param map    the minimap
     * @param moveX  the minimap mod's sideways move
     * @param boxX   the shift that keeps the icons under the Live box, 0 when it is not up
     * @param boxY   its downward part
     */
    public static boolean ignoreMove(Area normal, Area map, float moveX, int boxX, int boxY) {
        if (moveX >= 0) return false;
        Area shown = normal.moved(boxX, boxY);
        return shown.left() + moveX < 0 && !shown.overlaps(map);
    }
}
