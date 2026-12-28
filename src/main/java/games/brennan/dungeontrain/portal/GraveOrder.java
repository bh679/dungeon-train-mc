package games.brennan.dungeontrain.portal;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which deaths each copy of one graveyard names. The list is the one the graveyard opened with, each
 * new grave takes the next one, and a copy built again gets the ones it had. Copies are built nearest
 * first, so the newest deaths are by the door. After the last death it starts from the first again.
 */
final class GraveOrder<T> {

    /** One sign: which copy, and where in it. By place, because a doorway laid over a copy can hide some of its signs. */
    private record Grave(PortalRoomTiling.Tile tile, BlockPos spot) {}

    private final List<T> deaths;
    private final Map<Grave, Integer> graves = new HashMap<>();
    private int next;

    GraveOrder(List<T> deaths) {
        if (deaths.isEmpty()) throw new IllegalArgumentException("a graveyard needs somebody to bury");
        this.deaths = List.copyOf(deaths);
    }

    /** Who lies in the grave at {@code spot} of {@code tile}: the next death when it is new, else the one it had. */
    T at(PortalRoomTiling.Tile tile, BlockPos spot) {
        return deaths.get(graves.computeIfAbsent(new Grave(tile, spot), grave -> next++ % deaths.size()));
    }
}
