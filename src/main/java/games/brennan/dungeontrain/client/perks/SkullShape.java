package games.brennan.dungeontrain.client.perks;

/**
 * The shape a vanilla head makes in a slot, for {@link ThrowableOutline}: a head is a 3D block, with no flat
 * texture to read it from. Its 8 pixel cube is turned 45 degrees, tipped 30 and raised 3 pixels
 * ({@code models/item/template_skull.json}), which shows as a six-sided outline.
 */
final class SkullShape {

    private static final double HALF = 4.0, HEIGHT = 8.0, RAISED = 3.0, CENTRE = 8.0;
    private static final double TIP = Math.toRadians(30);

    /** Half the width: from the middle to the corner of the turned cube. */
    private static final double HALF_WIDTH = HALF * Math.sqrt(2);
    /** How much lower the near corner shows than the side ones, and higher the far one. */
    private static final double CORNER_DROP = HALF_WIDTH * Math.sin(TIP);
    /** The side corners' top and bottom. */
    private static final double SIDE_TOP = CENTRE - RAISED;
    private static final double SIDE_BOTTOM = SIDE_TOP + HEIGHT * Math.cos(TIP);

    private SkullShape() {}

    /** The shape on a {@code size} x {@code size} grid covering the 16 GUI pixel icon, row by row. */
    static boolean[] shape(int size) {
        boolean[] out = new boolean[size * size];
        double pixel = 16.0 / size;
        for (int i = 0; i < out.length; i++) out[i] = inside((i % size + 0.5) * pixel, (i / size + 0.5) * pixel);
        return out;
    }

    /** Whether GUI pixel position (x, y) from the icon's top left is on the head. */
    static boolean inside(double x, double y) {
        double out = Math.abs(x - CENTRE) / HALF_WIDTH;
        if (out > 1) return false;
        double corner = CORNER_DROP * (1 - out);
        return y >= SIDE_TOP - corner && y <= SIDE_BOTTOM + corner;
    }
}
