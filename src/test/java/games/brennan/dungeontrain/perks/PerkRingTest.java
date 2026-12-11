package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PerkRingTest {

    // PerkRing(bigMoons, moons, ringLevels, ringPoints, points, bigFull, moonsFull)

    @Test
    @DisplayName("the ring shows points mod 5; each completed five fills a moon")
    void modFive() {
        assertEquals(new PerkRing(0, 0, 0, 0, 0, 0, 0), PerkRing.of(0, 3));
        assertEquals(new PerkRing(0, 0, 1, 1, 1, 0, 0), PerkRing.of(1, 1));
        assertEquals(new PerkRing(0, 0, 5, 2, 2, 0, 0), PerkRing.of(5, 2));
        assertEquals(new PerkRing(0, 0, 5, 5, 5, 0, 0), PerkRing.of(5, 5), "no moon to carry into: the ring is full");
        assertEquals(new PerkRing(0, 1, 5, 3, 3, 0, 0), PerkRing.of(6, 3));
        assertEquals(new PerkRing(0, 1, 5, 0, 5, 0, 1), PerkRing.of(10, 5));
        assertEquals(new PerkRing(0, 1, 5, 5, 10, 0, 1), PerkRing.of(10, 10));
        assertEquals(new PerkRing(0, 5, 5, 3, 18, 0, 3), PerkRing.of(27, 18));
    }

    @Test
    @DisplayName("a five still filling gets a whole ring; the last five only its levels")
    void ringSlots() {
        assertEquals(new PerkRing(0, 1, 5, 3, 3, 0, 0), PerkRing.of(7, 3));
        assertEquals(new PerkRing(0, 1, 2, 1, 6, 0, 1), PerkRing.of(7, 6));
        PerkRing over = PerkRing.of(12, 99);
        assertEquals(12, over.points());
        assertEquals(2, over.ringLevels());
        assertEquals(2, over.ringPoints());
    }

    @Test
    @DisplayName("each completed fifty fills a star and the moons start again")
    void fifties() {
        assertEquals(new PerkRing(1, 9, 5, 4, 9, 0, 1), PerkRing.of(100, 9), "the reported case: 1 moon, 4 blocks");
        assertEquals(new PerkRing(1, 9, 5, 0, 50, 1, 0), PerkRing.of(100, 50));
        assertEquals(new PerkRing(1, 10, 5, 4, 104, 1, 10), PerkRing.of(105, 104));
        assertEquals(new PerkRing(1, 3, 5, 3, 58, 1, 1), PerkRing.of(70, 58));
        assertEquals(new PerkRing(1, 5, 5, 2, 27, 0, 5), PerkRing.of(56, 27), "moons enough for the fifty filling");
    }

    @Test
    @DisplayName("slots follow the unlock level: ten moons at most, then a star per fifty")
    void slots() {
        assertEquals(new PerkRing(0, 10, 5, 0, 0, 0, 0), PerkRing.of(55, 0));
        assertEquals(new PerkRing(1, 1, 5, 0, 0, 0, 0), PerkRing.of(56, 0));
        assertEquals(new PerkRing(1, 10, 5, 0, 0, 0, 0), PerkRing.of(105, 0));
        assertEquals(new PerkRing(2, 1, 5, 0, 0, 0, 0), PerkRing.of(106, 0));
    }

    @Test
    @DisplayName("stars and moons are whole: their fill is all or nothing")
    void wholeFills() {
        PerkRing r = PerkRing.of(70, 58);
        assertEquals(PerkRing.BIG, r.bigFill(0));
        assertEquals(PerkRing.LOOP, r.moonFill(0));
        assertEquals(0, r.moonFill(1));
        PerkRing part = PerkRing.of(70, 20);
        assertEquals(0, part.bigFill(0));
        assertEquals(PerkRing.LOOP, part.moonFill(3));
        assertEquals(0, part.moonFill(4));
    }

    @Test
    @DisplayName("the visual always adds up to the points")
    void readsBackEveryPoint() {
        for (int level = 1; level <= 300; level++) {
            for (int p = 0; p <= level; p++) {
                PerkRing r = PerkRing.of(level, p);
                String at = level + "/" + p;
                assertEquals(p, PerkRing.BIG * r.bigFull() + PerkRing.LOOP * r.moonsFull() + r.ringPoints(), at);
                assertTrue(r.ringPoints() >= 0 && r.ringPoints() <= r.ringLevels(), at);
                assertTrue(r.ringLevels() >= 1 && r.ringLevels() <= PerkRing.LOOP, at);
                assertTrue(r.bigFull() <= r.bigMoons(), at);
                assertTrue(r.moonsFull() <= r.moons() && r.moons() <= PerkRing.MOONS_PER_BIG, at);
            }
        }
    }

    @Test
    @DisplayName("unlock screen: a moon per five before the last, the ring holds the last 1 to 5 levels")
    void unlockScreen() {
        assertEquals(new PerkRing(0, 0, 0, 0, 0, 0, 0), PerkRing.ofUnlocks(0));
        assertEquals(new PerkRing(0, 0, 3, 0, 0, 0, 0), PerkRing.ofUnlocks(3));
        assertEquals(new PerkRing(0, 0, 5, 0, 0, 0, 0), PerkRing.ofUnlocks(5));
        assertEquals(new PerkRing(0, 1, 1, 0, 0, 0, 0), PerkRing.ofUnlocks(6), "the reported case: 1 moon, 1 segment");
        assertEquals(new PerkRing(0, 1, 5, 0, 0, 0, 0), PerkRing.ofUnlocks(10), "1 moon, 5 segments");
        assertEquals(new PerkRing(0, 2, 1, 0, 0, 0, 0), PerkRing.ofUnlocks(11));
        assertEquals(new PerkRing(0, 10, 5, 0, 0, 0, 0), PerkRing.ofUnlocks(55));
        assertEquals(new PerkRing(1, 1, 1, 0, 0, 0, 0), PerkRing.ofUnlocks(56));
        for (int level = 1; level <= 300; level++) {
            PerkRing r = PerkRing.ofUnlocks(level);
            assertEquals(level, PerkRing.BIG * r.bigMoons() + PerkRing.LOOP * r.moons() + r.ringLevels(), "level " + level);
            assertTrue(r.ringLevels() >= 1 && r.ringLevels() <= PerkRing.LOOP, "level " + level);
            assertTrue(r.moons() <= PerkRing.MOONS_PER_BIG, "level " + level);
        }
    }
}
