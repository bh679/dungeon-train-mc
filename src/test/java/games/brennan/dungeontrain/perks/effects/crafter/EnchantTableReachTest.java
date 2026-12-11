package games.brennan.dungeontrain.perks.effects.crafter;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.IntUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests for {@link EnchantTableReach}: where a table roll climbs from, and how many shelves it needs. */
final class EnchantTableReachTest {

    /** Vanilla 1.21.1 min-cost lines (base, per level above the first). */
    private static IntUnaryOperator cost(int base, int perLevel) {
        return level -> base + perLevel * (level - 1);
    }

    private static final IntUnaryOperator SHARPNESS = cost(1, 11);
    private static final IntUnaryOperator SMITE = cost(5, 8);
    private static final IntUnaryOperator THORNS = cost(10, 20);
    private static final IntUnaryOperator PROTECTION = cost(1, 11);

    private static final int BOOK = 1;
    private static final int DIAMOND = 10;
    private static final int GOLD = 22;

    @Test
    @DisplayName("the table's top power: book 36, diamond 40, gold 47")
    void maxPower() {
        assertEquals(36, EnchantTableReach.tableMaxPower(BOOK));
        assertEquals(40, EnchantTableReach.tableMaxPower(DIAMOND));
        assertEquals(47, EnchantTableReach.tableMaxPower(GOLD));
    }

    @Test
    @DisplayName("the table's top level is the highest one its power reaches, never above the vanilla max")
    void topLevel() {
        assertEquals(4, EnchantTableReach.tableTopLevel(SHARPNESS, 5, EnchantTableReach.tableMaxPower(BOOK)));
        assertEquals(4, EnchantTableReach.tableTopLevel(SHARPNESS, 5, EnchantTableReach.tableMaxPower(DIAMOND)));
        assertEquals(5, EnchantTableReach.tableTopLevel(SHARPNESS, 5, EnchantTableReach.tableMaxPower(GOLD)));
        assertEquals(5, EnchantTableReach.tableTopLevel(SMITE, 5, EnchantTableReach.tableMaxPower(DIAMOND)));
        assertEquals(2, EnchantTableReach.tableTopLevel(THORNS, 3, EnchantTableReach.tableMaxPower(BOOK)));
        assertEquals(4, EnchantTableReach.tableTopLevel(PROTECTION, 4, EnchantTableReach.tableMaxPower(BOOK)));
        assertEquals(1, EnchantTableReach.tableTopLevel(level -> 999, 3, 36));
    }

    @Test
    @DisplayName("shelves past 15 allow a level each 4: 16 +1, 20 +2, 24 +3, 28 +4; a full ring (32) lifts the limit")
    void shelfLevels() {
        assertEquals(0, EnchantTableReach.shelfLevels(0));
        assertEquals(0, EnchantTableReach.shelfLevels(15));
        assertEquals(1, EnchantTableReach.shelfLevels(16));
        assertEquals(1, EnchantTableReach.shelfLevels(19));
        assertEquals(2, EnchantTableReach.shelfLevels(20));
        assertEquals(3, EnchantTableReach.shelfLevels(24));
        assertEquals(4, EnchantTableReach.shelfLevels(28));
        assertEquals(4, EnchantTableReach.shelfLevels(31));
        assertEquals(EnchantTableReach.UNLIMITED, EnchantTableReach.shelfLevels(32));
        assertEquals(EnchantTableReach.UNLIMITED, EnchantTableReach.shelfLevels(32.5f));
        assertEquals(EnchantTableReach.UNLIMITED, EnchantTableReach.shelfLevels(64));
        for (int p = 17; p < 200; p++) {
            assertTrue(EnchantTableReach.shelfLevels(p) >= EnchantTableReach.shelfLevels(p - 1));
        }
    }

    @Test
    @DisplayName("only a roll on the table's top climbs, by the smaller of perk bonus and shelf levels")
    void rolledLevel() {
        assertEquals(4, EnchantTableReach.rolledLevel(4, 4, 4, 0));   // 15 shelves: vanilla
        assertEquals(5, EnchantTableReach.rolledLevel(4, 4, 4, 1));
        assertEquals(7, EnchantTableReach.rolledLevel(4, 4, 4, 3));
        assertEquals(8, EnchantTableReach.rolledLevel(4, 4, 4, 5));   // perk caps it
        assertEquals(3, EnchantTableReach.rolledLevel(3, 4, 4, 5));   // below the top: untouched
        assertEquals(4, EnchantTableReach.rolledLevel(4, 4, 0, 5));   // no perk
        assertEquals(6, EnchantTableReach.rolledLevel(2, 2, 4, 4));   // Thorns II -> VI
        int fullRing = EnchantTableReach.shelfLevels(EnchantTableReach.FULL_RING_POWER);
        assertEquals(12, EnchantTableReach.rolledLevel(4, 4, 8, fullRing));   // full ring: whole perk bonus
        assertEquals(8, EnchantTableReach.rolledLevel(4, 4, 8, EnchantTableReach.shelfLevels(31))); // one short: +4
    }

    @Test
    @DisplayName("the hint shows only with the perk and too few shelves")
    void hint() {
        assertFalse(EnchantTableReach.wantsMoreShelves(0, 0));
        assertTrue(EnchantTableReach.wantsMoreShelves(4, 0));
        assertTrue(EnchantTableReach.wantsMoreShelves(4, 3));
        assertFalse(EnchantTableReach.wantsMoreShelves(4, 4));
        assertFalse(EnchantTableReach.wantsMoreShelves(4, 5));
        assertTrue(EnchantTableReach.wantsMoreShelves(6, EnchantTableReach.shelfLevels(31)));
        assertFalse(EnchantTableReach.wantsMoreShelves(6, EnchantTableReach.shelfLevels(32)));
        assertFalse(EnchantTableReach.wantsMoreShelves(8, EnchantTableReach.shelfLevels(32)));
    }
}
