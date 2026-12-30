package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every boarded player earns the carriages they pass themselves. The single-player cases repeat
 * what the old one-leader rule did, so a lone rider counts exactly as before.
 */
final class CarriageCreditTest {

    private static final int GRACE = 6;
    private static final UUID ANA = UUID.nameUUIDFromBytes("ana".getBytes());
    private static final UUID BEN = UUID.nameUUIDFromBytes("ben".getBytes());
    private static final String OVERWORLD = "overworld";
    private static final String NETHER = "nether";

    private static Map<UUID, Integer> scan(CarriageCredit credit, String level, Map<UUID, Integer> boarded) {
        return credit.scan(level, boarded, Set.of());
    }

    @Test
    @DisplayName("boarding deep into the train earns nothing")
    void firstScanOnlyAnchors() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        assertEquals(0, scan(credit, OVERWORLD, Map.of(ANA, 40)).get(ANA));
    }

    @Test
    @DisplayName("a lone rider earns the signed carriages they move")
    void soloEarnsSignedDelta() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 5));
        assertEquals(2, scan(credit, OVERWORLD, Map.of(ANA, 7)).get(ANA));
        assertEquals(0, scan(credit, OVERWORLD, Map.of(ANA, 7)).get(ANA));
        assertEquals(-3, scan(credit, OVERWORLD, Map.of(ANA, 4)).get(ANA));
    }

    @Test
    @DisplayName("two riders each earn their own carriages")
    void eachEarnsTheirOwn() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 0, BEN, 0));
        Map<UUID, Integer> earned = scan(credit, OVERWORLD, Map.of(ANA, 0, BEN, 3));
        assertEquals(0, earned.get(ANA));
        assertEquals(3, earned.get(BEN));
    }

    @Test
    @DisplayName("a late joiner anchors at zero while the others keep earning")
    void lateJoinerAnchors() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 50));
        Map<UUID, Integer> earned = scan(credit, OVERWORLD, Map.of(ANA, 51, BEN, 51));
        assertEquals(1, earned.get(ANA));
        assertEquals(0, earned.get(BEN));
        assertEquals(1, scan(credit, OVERWORLD, Map.of(ANA, 51, BEN, 52)).get(BEN));
    }

    @Test
    @DisplayName("one rider stepping off changes nothing for the other, and nothing is earned twice")
    void steppingOffDoesNotHandOver() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 10, BEN, 2));
        for (int i = 0; i <= GRACE; i++) {
            assertEquals(0, scan(credit, OVERWORLD, Map.of(BEN, 2)).get(BEN));
        }
        assertFalse(credit.remembers(ANA));
        assertEquals(1, scan(credit, OVERWORLD, Map.of(BEN, 3)).get(BEN));
    }

    @Test
    @DisplayName("a moment off the train at a joint keeps the carriages crossed")
    void jointWithinGraceKeepsDelta() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 5));
        for (int i = 0; i < GRACE; i++) scan(credit, OVERWORLD, Map.of());
        assertEquals(1, scan(credit, OVERWORLD, Map.of(ANA, 6)).get(ANA));
    }

    @Test
    @DisplayName("off the train past the grace, then back on somewhere else, earns nothing for the gap")
    void pastGraceReanchors() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 5));
        for (int i = 0; i <= GRACE; i++) scan(credit, OVERWORLD, Map.of());
        assertFalse(credit.remembers(ANA));
        assertEquals(0, scan(credit, OVERWORLD, Map.of(ANA, 30)).get(ANA));
    }

    @Test
    @DisplayName("a second dimension's scans neither age nor pay out this dimension's rider")
    void levelsAreIndependent() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 5));
        scan(credit, NETHER, Map.of(BEN, 100));
        for (int i = 0; i < GRACE * 3; i++) {
            assertEquals(1, scan(credit, NETHER, Map.of(BEN, 101 + i)).get(BEN));
        }
        assertTrue(credit.remembers(ANA));
        assertEquals(2, scan(credit, OVERWORLD, Map.of(ANA, 7)).get(ANA));
    }

    @Test
    @DisplayName("changing dimension re-anchors on the new train")
    void changingLevelReanchors() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 5));
        assertEquals(0, scan(credit, NETHER, Map.of(ANA, 90)).get(ANA));
        assertEquals(1, scan(credit, NETHER, Map.of(ANA, 91)).get(ANA));
    }

    @Test
    @DisplayName("logging out or dying forgets the last carriage")
    void forgetDropsAnchor() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 5, BEN, 5));
        credit.forget(ANA);
        Map<UUID, Integer> earned = scan(credit, OVERWORLD, Map.of(ANA, 60, BEN, 6));
        assertEquals(0, earned.get(ANA));
        assertEquals(1, earned.get(BEN));
    }

    @Test
    @DisplayName("a replaced train re-anchors its riders and leaves another dimension's alone")
    void forgetLevelDropsOnlyThatLevel() {
        CarriageCredit credit = new CarriageCredit(GRACE);
        scan(credit, OVERWORLD, Map.of(ANA, 237));
        scan(credit, NETHER, Map.of(BEN, 10));
        credit.forgetLevel(OVERWORLD);
        assertEquals(0, scan(credit, OVERWORLD, Map.of(ANA, 219)).get(ANA));
        assertEquals(1, scan(credit, NETHER, Map.of(BEN, 11)).get(BEN));
    }
}
