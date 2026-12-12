package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * {@link TradeEverythingBridge#KEY_PAYOUT_EMERALDS} — one key alone sells for the stated
 * emeralds after the villager tax (TE's 0.75 payout margin), no more, no less.
 */
final class TradeEverythingKeyValueTest {

    private static final int EMERALD = 256;

    /** Emeralds one item pays out after the margin, floored as TE does. */
    private static int payout(int value256ths) {
        return (int) Math.floor(value256ths * TradeEverythingBridge.PAYOUT_MARGIN / EMERALD);
    }

    @ParameterizedTest(name = "{0} → {1} emeralds")
    @DisplayName("each key pays exactly its emeralds after tax")
    @CsvSource({
        "minecraft:trial_key, 7",
        "minecraft:ominous_trial_key, 18",
        "dungeontrain:dungeon_trial_key, 54",
        "dungeontrain:tribute_key, 15",
    })
    void paysExactly(String id, int emeralds) {
        Integer stated = TradeEverythingBridge.KEY_PAYOUT_EMERALDS.get(id);
        assertNotNull(stated, id + " has no key value");
        assertEquals(emeralds, stated);
        int value = TradeEverythingBridge.payoutTo256ths(stated);
        assertEquals(emeralds, payout(value), id + " payout");
        assertEquals(emeralds - 1, payout(value - 1), id + " is the smallest value that pays it");
    }

    @ParameterizedTest(name = "{0} emeralds")
    @DisplayName("payoutTo256ths is exact well past the 22-per-emerald range")
    @CsvSource({"1", "7", "18", "31", "32", "54", "64"})
    void helperExact(int emeralds) {
        assertEquals(emeralds, payout(TradeEverythingBridge.payoutTo256ths(emeralds)));
        assertEquals(emeralds - 1, payout(TradeEverythingBridge.payoutTo256ths(emeralds) - 1));
    }

    @Test
    @DisplayName("exactly the four vault keys are priced")
    void coversFourKeys() {
        assertEquals(
            Set.of("minecraft:trial_key", "minecraft:ominous_trial_key", "dungeontrain:dungeon_trial_key",
                "dungeontrain:tribute_key"),
            TradeEverythingBridge.KEY_PAYOUT_EMERALDS.keySet());
    }
}
