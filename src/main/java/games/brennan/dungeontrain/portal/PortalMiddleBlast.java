package games.brennan.dungeontrain.portal;

/**
 * Which block of the room each block of the middle carriage answers to when the room is blown up.
 *
 * <p>A pair is three carriages of train, {@code ENTRY | middle | EXIT}. The two ends have a twin
 * standing at the room's doors, so {@link PortalEditMirror} copies a blast to them block for block.
 * The middle has no twin: the room is what stands where it would be, at whatever size its author
 * built it. So the room is laid over the middle in proportion instead: front to front, floor to
 * floor, left to left.</p>
 *
 * <p><b>One room block per middle block.</b> A room is usually the bigger of the two, so several of
 * its blocks share one of the middle's. Breaking that one for any of them wiped the whole carriage
 * out while parts of the room still stood. Asking a single block instead means the middle loses
 * about the share of itself that the room lost.</p>
 *
 * <p><b>Shell to shell.</b> The room's outermost layer on an axis is the middle's outermost layer on
 * that axis, and everything between is scaled into everything between, so a wall only ever answers
 * to a wall and never to the furniture beside it.</p>
 *
 * <p>No Minecraft types, so it unit-tests without a NeoForge bootstrap.</p>
 */
public final class PortalMiddleBlast {

    private PortalMiddleBlast() {}

    /**
     * The room cell that {@code cell} of the middle carriage answers to, along one axis.
     *
     * @param cell       a cell of the middle, {@code 0} to {@code middleSize - 1}. Under
     *                   {@link PortalCorridorKind#LONG} the middle is one or two blocks thick, so it
     *                   has ends and no inside; a single block is its front end
     * @param middleSize the middle's size on this axis
     * @param roomSize   the room's size on this axis
     */
    public static int roomCellFor(int cell, int middleSize, int roomSize) {
        if (cell <= 0 || roomSize < 2) return 0;
        if (cell >= middleSize - 1) return roomSize - 1;
        int roomInside = roomSize - 2;
        // The centre of this cell's share of the room, so a big room is sampled evenly.
        return Math.min(roomSize - 1, 1 + (2 * cell - 1) * roomInside / (2 * (middleSize - 2)));
    }
}
