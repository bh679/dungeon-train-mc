package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PerkRingTest {

    @Test
    @DisplayName("each full five before the last is a moon; the ring keeps 1 to 5")
    void split() {
        assertEquals(new PerkRing(0, 0, 0, 0, 0), PerkRing.of(0, 3));
        assertEquals(new PerkRing(0, 0, 1, 1, 1), PerkRing.of(1, 1));
        assertEquals(new PerkRing(0, 0, 5, 2, 2), PerkRing.of(5, 2));
        assertEquals(new PerkRing(0, 1, 1, 0, 3), PerkRing.of(6, 3));
        assertEquals(new PerkRing(0, 1, 5, 5, 10), PerkRing.of(10, 10));
        assertEquals(new PerkRing(0, 5, 2, 0, 18), PerkRing.of(27, 18));
    }

    @Test
    @DisplayName("ten moons at most; the next five turns ten of them into one big moon of 50")
    void bigMoons() {
        assertEquals(new PerkRing(0, 10, 5, 0, 0), PerkRing.of(55, 0));
        assertEquals(new PerkRing(1, 1, 1, 0, 0), PerkRing.of(56, 0));
        assertEquals(new PerkRing(1, 1, 5, 0, 7), PerkRing.of(60, 7));
        assertEquals(new PerkRing(1, 10, 5, 0, 0), PerkRing.of(105, 0));
        assertEquals(new PerkRing(2, 1, 1, 0, 0), PerkRing.of(106, 0));
    }

    @Test
    @DisplayName("points fill the big moons, then the small ones, then the ring")
    void fillOrder() {
        PerkRing r = PerkRing.of(27, 18);
        assertEquals(5, r.moonFill(0));
        assertEquals(5, r.moonFill(2));
        assertEquals(3, r.moonFill(3));
        assertEquals(0, r.moonFill(4));
        PerkRing full = PerkRing.of(12, 99);
        assertEquals(12, full.points());
        assertEquals(2, full.ringPoints());
        PerkRing big = PerkRing.of(70, 58);
        assertEquals(new PerkRing(1, 3, 5, 0, 58), big);
        assertEquals(50, big.bigFill(0));
        assertEquals(5, big.moonFill(0));
        assertEquals(3, big.moonFill(1));
        assertEquals(0, big.moonFill(2));
        PerkRing part = PerkRing.of(70, 20);
        assertEquals(20, part.bigFill(0));
        assertEquals(0, part.moonFill(0));
    }
}
