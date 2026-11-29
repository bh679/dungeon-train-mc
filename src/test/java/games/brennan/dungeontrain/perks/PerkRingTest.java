package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PerkRingTest {

    @Test
    @DisplayName("each full five before the last is a moon; the ring keeps 1 to 5")
    void split() {
        assertEquals(new PerkRing(0, 0, 0, 0), PerkRing.of(0, 3));
        assertEquals(new PerkRing(0, 1, 1, 1), PerkRing.of(1, 1));
        assertEquals(new PerkRing(0, 5, 2, 2), PerkRing.of(5, 2));
        assertEquals(new PerkRing(1, 1, 0, 3), PerkRing.of(6, 3));
        assertEquals(new PerkRing(1, 5, 5, 10), PerkRing.of(10, 10));
        assertEquals(new PerkRing(5, 2, 0, 18), PerkRing.of(27, 18));
        assertEquals(new PerkRing(11, 5, 0, 7), PerkRing.of(60, 7));
    }

    @Test
    @DisplayName("points fill the moons in order, then the ring")
    void fillOrder() {
        PerkRing r = PerkRing.of(27, 18);
        assertEquals(5, r.moonFill(0));
        assertEquals(5, r.moonFill(2));
        assertEquals(3, r.moonFill(3));
        assertEquals(0, r.moonFill(4));
        PerkRing full = PerkRing.of(12, 99);
        assertEquals(12, full.points());
        assertEquals(2, full.ringPoints());
    }
}
