package games.brennan.dungeontrain.portal;

/**
 * The half turn between two worlds' views of one live room.
 *
 * <p>Two players meet in a live room without either changing world: each world stamps the same room,
 * and the players walk in from opposite ends. So what one world calls room-local {@code (x, z)} the
 * other calls {@code (length - x, width - z)}: the same room turned 180 degrees about its centre.
 * Y is shared.</p>
 *
 * <p>Every method here is its own inverse: turning twice gives the input back. That is what lets
 * both worlds run the same code on what they receive, with no notion of which one is "the turned
 * one".</p>
 *
 * <p>The frame is the room box. Its hallways are simply the points before {@code x = 0} and past
 * {@code x = length}, and they convert like any other point: a point in one world's entry hallway
 * lands in the other's exit hallway. See {@link PortalLiveFrame} for where the box sits in a world.</p>
 *
 * <p>No Minecraft types, so it unit-tests without a NeoForge bootstrap.</p>
 *
 * @param length the room box's size along X, the way the train runs
 * @param width  the room box's size along Z
 */
public record PortalLiveTurn(int length, int width) {

    /** A point in room-local space. */
    public record Point(double x, double y, double z) {}

    /** A block cell in room-local space. */
    public record Cell(int x, int y, int z) {}

    public PortalLiveTurn {
        if (length <= 0 || width <= 0) {
            throw new IllegalArgumentException("live room frame " + length + " x " + width);
        }
    }

    /** Where a point in one world's view of the room is in the other's. */
    public Point turn(double x, double y, double z) {
        return new Point(length - x, y, width - z);
    }

    /** {@link #turn(double, double, double)} for a point already held as one. */
    public Point turn(Point point) {
        return turn(point.x(), point.y(), point.z());
    }

    /**
     * Which block cell in the other world's view is this one.
     *
     * <p>Not {@link #turn} applied to the cell's corner: a cell covers {@code [x, x + 1)}, and that
     * span turns onto {@code (length - x - 1, length - x]}, which is the cell one lower.</p>
     */
    public Cell turnCell(int x, int y, int z) {
        return new Cell(length - 1 - x, y, width - 1 - z);
    }

    /** {@link #turnCell(int, int, int)} for a cell already held as one. */
    public Cell turnCell(Cell cell) {
        return turnCell(cell.x(), cell.y(), cell.z());
    }

    /**
     * A yaw seen from the other world, in degrees, wrapped to {@code [-180, 180)}.
     *
     * <p>For body yaw and head yaw alike. Pitch needs no turning: the turn is about the vertical.</p>
     */
    public static float turnYaw(float yawDegrees) {
        float turned = (yawDegrees + 180f) % 360f;
        if (turned >= 180f) turned -= 360f;
        if (turned < -180f) turned += 360f;
        return turned;
    }

    /** A velocity or knockback seen from the other world: X and Z flip, Y is kept. */
    public static Point turnVelocity(double dx, double dy, double dz) {
        return new Point(-dx, dy, -dz);
    }
}
