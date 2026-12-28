package games.brennan.dungeontrain.portal;

import net.minecraft.core.BlockPos;

import java.util.HashSet;
import java.util.Set;

/**
 * Which player heads one graveyard shows: the first {@value #MAX}, counted over all of its copies.
 * Copies are built nearest first, so those are the heads closest to the door. A head once kept is kept
 * when its copy is built again, and one left out stays out.
 */
final class GraveHeads {

    static final int MAX = 10;

    private record Head(PortalRoomTiling.Tile tile, BlockPos spot) {}

    private final Set<Head> kept = new HashSet<>();

    /** Whether the head at {@code spot} of {@code tile} may stand. */
    boolean keep(PortalRoomTiling.Tile tile, BlockPos spot) {
        Head head = new Head(tile, spot);
        if (kept.contains(head)) return true;
        return kept.size() < MAX && kept.add(head);
    }

    /** Count a head that already stands in a copy put back as a player left it: that one always stays. */
    void count(PortalRoomTiling.Tile tile, BlockPos spot) {
        kept.add(new Head(tile, spot));
    }
}
