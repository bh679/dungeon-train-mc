package games.brennan.dungeontrain.trader.consign;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ActionThrottleTest {

    @Test
    void oneMarketActionAtATime() {
        ActionThrottle t = new ActionThrottle();
        assertTrue(t.tryMarket(100));
        assertFalse(t.tryMarket(101));
        assertFalse(t.tryMarket(500));
        t.marketDone(500);
        assertFalse(t.marketInFlight());
    }

    @Test
    void aCooldownFollowsEachAnswer() {
        ActionThrottle t = new ActionThrottle();
        assertTrue(t.tryMarket(0));
        t.marketDone(5);
        assertFalse(t.tryMarket(5 + ActionThrottle.MARKET_COOLDOWN_TICKS - 1));
        assertTrue(t.tryMarket(5 + ActionThrottle.MARKET_COOLDOWN_TICKS));
    }

    @Test
    void fillsComeInABurstThenRefill() {
        ActionThrottle t = new ActionThrottle();
        for (int i = 0; i < ActionThrottle.LOCAL_BURST; i++) assertTrue(t.tryLocal(10));
        assertFalse(t.tryLocal(10));
        assertFalse(t.tryLocal(10 + ActionThrottle.LOCAL_REFILL_TICKS - 1));
        assertTrue(t.tryLocal(10 + ActionThrottle.LOCAL_REFILL_TICKS));
        assertFalse(t.tryLocal(10 + ActionThrottle.LOCAL_REFILL_TICKS));
    }

    @Test
    void theRefillNeverExceedsTheBurst() {
        ActionThrottle t = new ActionThrottle();
        assertTrue(t.tryLocal(0));
        long later = 100_000;
        for (int i = 0; i < ActionThrottle.LOCAL_BURST; i++) assertTrue(t.tryLocal(later));
        assertFalse(t.tryLocal(later));
    }

    @Test
    void fillsDontBlockMarketActions() {
        ActionThrottle t = new ActionThrottle();
        for (int i = 0; i < 20; i++) t.tryLocal(0);
        assertTrue(t.tryMarket(0));
    }
}
