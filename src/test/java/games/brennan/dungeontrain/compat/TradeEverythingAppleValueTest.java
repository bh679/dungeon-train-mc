package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@link TradeEverythingBridge#APPLE_PAYOUT_EMERALDS} — each perk-point apple sells for 5 emeralds per
 * point it gives, after the villager tax (TE's 0.75 payout margin).
 */
final class TradeEverythingAppleValueTest {

    private static final int EMERALD = 256;

    /** Emeralds one item pays out after the villager's whole cut, floored as TE does. */
    private static int payout(int value256ths) {
        return (int) Math.floor(VillagerFee.countedUnits(value256ths) * TradeEverythingBridge.PAYOUT_MARGIN / EMERALD);
    }

    @ParameterizedTest(name = "{0} ({1} points) → {2} emeralds")
    @DisplayName("each apple pays 5 emeralds per perk point after tax")
    @CsvSource({
        "dungeontrain:cosmic_apple, 1, 5",
        "dungeontrain:celestial_bite, 5, 25",
        "dungeontrain:violet_core, 10, 50",
    })
    void paysPerPoint(String id, int points, int emeralds) {
        Integer stated = TradeEverythingBridge.APPLE_PAYOUT_EMERALDS.get(id);
        assertNotNull(stated, id + " has no apple value");
        assertEquals(points * TradeEverythingBridge.EMERALDS_PER_PERK_POINT, stated);
        assertEquals(emeralds, stated);
        int value = TradeEverythingBridge.payoutTo256ths(stated);
        assertEquals(emeralds, payout(value), id + " payout");
        assertEquals(emeralds - 1, payout(value - 1), id + " is the smallest value that pays it");
    }

    @Test
    @DisplayName("exactly the three apples are priced")
    void coversThreeApples() {
        assertEquals(
            Set.of("dungeontrain:cosmic_apple", "dungeontrain:celestial_bite", "dungeontrain:violet_core"),
            TradeEverythingBridge.APPLE_PAYOUT_EMERALDS.keySet());
    }
}
