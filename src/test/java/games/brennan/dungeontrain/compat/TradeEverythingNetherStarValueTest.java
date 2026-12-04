package games.brennan.dungeontrain.compat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TradeEverythingBridge#NETHER_STAR_VALUE_SIXTEENTHS} — the Nether Star is worth 32 emeralds,
 * and the beacon (priced by TE from its recipe) follows it.
 */
final class TradeEverythingNetherStarValueTest {

    /** TE's values for the beacon's other ingredients: glass is COMMON (1), obsidian a TE default (4). */
    private static final int GLASS = 1;
    private static final int OBSIDIAN = 4;

    @Test
    @DisplayName("a Nether Star is worth 32 emeralds")
    void starIs32Emeralds() {
        assertEquals(32 * 16, TradeEverythingBridge.NETHER_STAR_VALUE_SIXTEENTHS);
    }

    @Test
    @DisplayName("a beacon's materials are worth about 33 emeralds and pay out at least 24")
    void beaconFollowsStar() {
        int beacon = 5 * GLASS + 3 * OBSIDIAN + TradeEverythingBridge.NETHER_STAR_VALUE_SIXTEENTHS;
        assertEquals(529, beacon);
        int paidEmeralds = (int) Math.floor(beacon * TradeEverythingBridge.PAYOUT_MARGIN / 16);
        assertTrue(paidEmeralds >= 24, "beacon pays " + paidEmeralds);
    }
}
