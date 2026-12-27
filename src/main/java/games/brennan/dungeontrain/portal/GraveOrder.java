package games.brennan.dungeontrain.portal;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Which deaths each copy of one graveyard names. The list is the one the graveyard opened with, each
 * new copy takes the next ones, and a copy built again gets the ones it had. Copies are built nearest
 * first, so the newest deaths are by the door. After the last death it starts from the first again.
 */
final class GraveOrder<T> {

    private final List<T> deaths;
    private final Map<PortalRoomTiling.Tile, Integer> starts = new HashMap<>();
    private int next;

    GraveOrder(List<T> deaths) {
        if (deaths.isEmpty()) throw new IllegalArgumentException("a graveyard needs somebody to bury");
        this.deaths = List.copyOf(deaths);
    }

    /** The first index of {@code tile}'s graves, claiming {@code count} of them the first time it is asked. */
    int startOf(PortalRoomTiling.Tile tile, int count) {
        Integer known = starts.get(tile);
        if (known != null) return known;
        int start = next;
        starts.put(tile, start);
        next = (next + count) % deaths.size();
        return start;
    }

    T at(int index) {
        return deaths.get(Math.floorMod(index, deaths.size()));
    }
}
