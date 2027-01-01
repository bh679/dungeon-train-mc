package games.brennan.dungeontrain.portal;

import java.util.function.IntPredicate;

/**
 * Which standing rooms no seal plane can hide: the ones that reach across the edge of the sunk band.
 *
 * <p>{@link PortalSealPlane} hides whole chunk sections, by which side of a floor or a lid they are on. Near
 * the band's edge the two sides share sections: a basement room runs on into the sunk sea, and a room over
 * the band's lid runs out past the lid's end. Those rooms are sent to clients, which draw the land beside
 * them in their place ({@code client.portal.ClientPortalRoomHide}).</p>
 *
 * <p>No Minecraft types, so it unit-tests without a NeoForge bootstrap.</p>
 */
public final class PortalEdgeRooms {

    private static final int CHUNK = 16;

    private PortalEdgeRooms() {}

    /**
     * Whether a room spanning {@code [minX, maxX]} and {@code [minY, maxY]} (inclusive) stands across the edge.
     *
     * @param bedrockY     the stock terrain floor; a room wholly under it is a basement one
     * @param lidY         the sunk band's lid; a room wholly over it, touching the band, stands on that lid
     * @param sunkColumnAt whether the chunk whose centre column is given is sunk
     */
    public static boolean crosses(int minX, int maxX, int minY, int maxY, int bedrockY, int lidY,
                                  IntPredicate sunkColumnAt) {
        if (maxY < bedrockY) {
            // Within the chunk the seal keeps drawn for the sea's spill, as well as in the band itself.
            int spill = PortalSealPlane.StockFloor.SPILL;
            return anyChunk(minX - spill, maxX + spill, sunkColumnAt);
        }
        return minY >= lidY && anyChunk(minX, maxX, sunkColumnAt) && anyChunk(minX, maxX, sunkColumnAt.negate());
    }

    private static boolean anyChunk(int minX, int maxX, IntPredicate test) {
        for (int chunk = Math.floorDiv(minX, CHUNK); chunk <= Math.floorDiv(maxX, CHUNK); chunk++) {
            if (test.test(chunk * CHUNK + CHUNK / 2)) return true;
        }
        return false;
    }
}
