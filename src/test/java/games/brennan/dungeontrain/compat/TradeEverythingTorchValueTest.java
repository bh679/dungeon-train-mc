package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link TradeEverythingBridge#TORCH_VALUES_256THS}: crafting torches never adds trade value. */
final class TradeEverythingTorchValueTest {

    /** Torches one craft makes. */
    private static final int PER_CRAFT = 4;
    /** TE's prices for the ingredients every torch shares, in 256ths of an emerald. */
    private static final int COAL = 16;
    private static final int STICK = 2;
    /** What a coal costs at a villager buying 15 for an emerald: TE pays out at the dearer rate. */
    private static final int COAL_PAYOUT = Math.max(COAL, 256 / 15);
    /** TE's {@code TradePricer.ACCEPTABLE_OVERPAY}: a batch losing more than this is skipped for a bigger one. */
    private static final double ACCEPTABLE_ROUNDING_LOSS = 0.10;
    private static final int STACK = 64;

    /** Coal a coal-buying villager hands over for a stack of 64, by the row TE's {@code TradePricer.quote} settles on. */
    private static int coalForStack(int value256ths) {
        double perItem = value256ths * TradeEverythingBridge.PAYOUT_MARGIN;
        for (int items = 1; items <= STACK; items++) {
            double paid = items * perItem;
            int coal = (int) Math.floor(paid / COAL_PAYOUT);
            if (coal < 1) continue;
            if (items == 1 || (paid - coal * COAL_PAYOUT) / paid <= ACCEPTABLE_ROUNDING_LOSS) {
                return STACK / items * coal;
            }
        }
        throw new AssertionError("no batch within tolerance for value " + value256ths);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("four torches are never worth more than what they are crafted from")
    @CsvSource({
        "torch, 0",
        "copper_torch, 3",
        "soul_torch, 16",
    })
    void craftingAddsNoValue(String path, int extraMaterial) {
        int crafted = PER_CRAFT * TradeEverythingBridge.TORCH_VALUES_256THS.get(path);
        int ingredients = COAL + STICK + extraMaterial;
        assertTrue(crafted <= ingredients, path + ": " + crafted + " out of " + ingredients);
    }

    @Test
    @DisplayName("a stack of torches sells for less coal than it took to craft")
    void coalNeverGrows() {
        int coalUsed = STACK / PER_CRAFT;
        assertEquals(42, coalForStack(COAL), "the flat common price this replaces");
        assertEquals(10, coalForStack(TradeEverythingBridge.TORCH_VALUES_256THS.get("torch")));
        assertTrue(coalForStack(TradeEverythingBridge.TORCH_VALUES_256THS.get("copper_torch")) < coalUsed);
    }

    @Test
    @DisplayName("every priced torch is covered above, and lanterns keep the common price")
    void coverage() {
        assertEquals(Set.of("torch", "copper_torch", "soul_torch"),
            TradeEverythingBridge.TORCH_VALUES_256THS.keySet());
        TradeEverythingBridge.LANTERN_VALUES_256THS.forEach((path, value) -> assertEquals(16, value, path));
    }
}
