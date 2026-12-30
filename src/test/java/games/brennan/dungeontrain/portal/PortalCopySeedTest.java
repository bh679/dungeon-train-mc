package games.brennan.dungeontrain.portal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/** {@link PortalCopySeed}: no two copies of a repeating room roll the same room. */
final class PortalCopySeedTest {

    private static final int REACH = 100;
    private static final int COPIES = (2 * REACH + 1) * (2 * REACH + 1);

    private static int base(int pairKey) {
        return Objects.hash("ender".hashCode(), pairKey);
    }

    private static int index(int base, int x, int z) {
        return PortalCopySeed.indexFor(base, new PortalRoomTiling.Tile(x, z));
    }

    private static void addAll(Set<Integer> seen, int base) {
        for (int x = -REACH; x <= REACH; x++) {
            for (int z = -REACH; z <= REACH; z++) seen.add(index(base, x, z));
        }
    }

    @Test
    @DisplayName("one step along and 31 back sideways is a different room")
    void theOldRepeatIsGone() {
        int base = base(42);
        assertEquals(Objects.hash(base, 1, 0), Objects.hash(base, 2, -31), "the repeat being fixed");
        assertNotEquals(index(base, 1, 0), index(base, 2, -31));
        assertNotEquals(index(base, 0, 0), index(base, 1, -31));
    }

    @Test
    @DisplayName("every copy within 100 rooms has its own index")
    void noRepeatsInOneRoom() {
        for (int pairKey : new int[]{0, 7, 42, 5000}) {
            Set<Integer> seen = new HashSet<>();
            addAll(seen, base(pairKey));
            assertEquals(COPIES, seen.size(), "carriage " + pairKey);
        }
    }

    @Test
    @DisplayName("neighbouring carriages do not share copies")
    void neighbouringCarriagesDoNotOverlap() {
        Set<Integer> seen = new HashSet<>();
        for (int pairKey = 20; pairKey < 25; pairKey++) addAll(seen, base(pairKey));
        assertEquals(5 * COPIES, seen.size());
    }

    @Test
    @DisplayName("the arrival room rolls what it always rolled")
    void arrivalRoomIsUnchanged() {
        assertEquals(Objects.hash(base(42), 0, 0), PortalCopySeed.indexFor(base(42), PortalRoomTiling.Tile.BASE));
    }

    @Test
    @DisplayName("a copy stamped again rolls the same room")
    void sameTileSameIndex() {
        assertEquals(index(base(42), -3, 9), index(base(42), -3, 9));
    }
}
