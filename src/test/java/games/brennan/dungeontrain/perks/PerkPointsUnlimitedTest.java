package games.brennan.dungeontrain.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PerkPointsUnlimitedTest {

    @Test
    @DisplayName("a normal spend lowers the balance by the cost")
    void normalSpendLowers() {
        assertEquals(3, PerkPoints.afterSpend(5, 2, false));
    }

    @Test
    @DisplayName("an unlimited spend keeps the balance full")
    void unlimitedSpendKeepsFull() {
        assertEquals(PerkPoints.UNLIMITED_BALANCE, PerkPoints.afterSpend(PerkPoints.UNLIMITED_BALANCE, 40, true));
    }

    @Test
    @DisplayName("a new life starts empty, or full when unlimited")
    void newLife() {
        assertEquals(0, PerkPoints.newLifeBalance(false));
        assertEquals(PerkPoints.UNLIMITED_BALANCE, PerkPoints.newLifeBalance(true));
    }
}
