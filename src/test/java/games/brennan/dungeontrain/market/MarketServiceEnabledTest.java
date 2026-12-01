package games.brennan.dungeontrain.market;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The market runs in every build; only {@code -Ddungeontrain.market=false} turns it off. */
class MarketServiceEnabledTest {

    @Test
    void onWhenTheSwitchIsUnset() {
        assertTrue(MarketService.enabledBy(null));
    }

    @Test
    void onForTheOldOptInFlag() {
        assertTrue(MarketService.enabledBy("true"));
        assertTrue(MarketService.enabledBy(""));
    }

    @Test
    void offOnlyWhenSwitchedOff() {
        assertFalse(MarketService.enabledBy("false"));
        assertFalse(MarketService.enabledBy(" FALSE "));
    }
}
