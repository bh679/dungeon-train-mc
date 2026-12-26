package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link DirectEmeraldPayout}: when goods the villager buys back turn into emeralds outright. */
class DirectEmeraldPayoutTest {

    private static int emeralds(int goods, int base, int live, int perTrade) {
        return DirectEmeraldPayout.emeralds(goods, base, live, perTrade, 64);
    }

    @Test
    @DisplayName("A slime block's 6 leather pays the row's 1 emerald; 12 pays 2")
    void exactFillsPayEmeralds() {
        assertEquals(1, emeralds(6, 6, 6, 1));
        assertEquals(2, emeralds(12, 6, 6, 1));
        assertEquals(6, emeralds(12, 6, 6, 3));
    }

    @Test
    @DisplayName("Goods that don't fill the row exactly stay goods")
    void leftoversStayGoods() {
        assertEquals(0, emeralds(4, 6, 6, 1));
        assertEquals(0, emeralds(8, 6, 6, 1));
    }

    @Test
    @DisplayName("A discounted row is left to its own limited uses")
    void discountedRowsStayGoods() {
        assertEquals(0, emeralds(6, 6, 1, 1));
        assertEquals(0, emeralds(6, 6, 3, 1));
    }

    @Test
    @DisplayName("A row that has gone up is matched at the price shown")
    void raisedRowsUseTheLivePrice() {
        assertEquals(0, emeralds(6, 6, 8, 1));
        assertEquals(1, emeralds(8, 6, 8, 1));
    }

    @Test
    @DisplayName("Emeralds past a stack and empty counts stay goods")
    void limits() {
        assertEquals(64, emeralds(64, 1, 1, 1));
        assertEquals(0, emeralds(64, 1, 1, 2));
        assertEquals(0, emeralds(0, 6, 6, 1));
        assertEquals(0, emeralds(6, 0, 0, 1));
        assertEquals(0, emeralds(6, 6, 6, 0));
    }
}
