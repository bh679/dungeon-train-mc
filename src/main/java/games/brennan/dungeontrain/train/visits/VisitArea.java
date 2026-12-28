package games.brennan.dungeontrain.train.visits;

/** Which part of a build's box a cell is in, for "Changed the walls." Pure. */
public final class VisitArea {

    public static final String FLOOR = "floor", WALLS = "walls", ROOF = "roof", INSIDE = "";

    private VisitArea() {}

    /** The part holding cell {@code (x,y,z)} of an {@code l × h × w} box, counted from its lowest corner. */
    public static String of(int x, int y, int z, int l, int h, int w) {
        if (y <= 0) return FLOOR;
        if (y >= h - 1) return ROOF;
        return x <= 0 || x >= l - 1 || z <= 0 || z >= w - 1 ? WALLS : INSIDE;
    }
}
