package games.brennan.dungeontrain.trader.consign;

/**
 * Paces one window's actions. A market action waits until the last one has answered and a short
 * cooldown has passed; slot fills and picks share a small allowance that refills over time. A refused
 * action is simply not done. Time is the server tick. Pure, for tests.
 */
final class ActionThrottle {

    /** Ticks after a market action answers before the next one is taken. */
    static final int MARKET_COOLDOWN_TICKS = 10;
    /** Fills and picks that can come at once. */
    static final int LOCAL_BURST = 5;
    /** Ticks for one more fill or pick to become available. */
    static final int LOCAL_REFILL_TICKS = 4;

    private boolean marketInFlight;
    private long marketDoneAt = Long.MIN_VALUE / 2;
    private int localTokens = LOCAL_BURST;
    private long localRefilledAt;
    private boolean localStarted;

    /** Takes a market action now if allowed; the caller must call {@link #marketDone} when it answers. */
    boolean tryMarket(long now) {
        if (marketInFlight || now - marketDoneAt < MARKET_COOLDOWN_TICKS) return false;
        marketInFlight = true;
        return true;
    }

    void marketDone(long now) {
        marketInFlight = false;
        marketDoneAt = now;
    }

    boolean marketInFlight() {
        return marketInFlight;
    }

    /** Takes a fill or pick now if the allowance has one left. */
    boolean tryLocal(long now) {
        if (!localStarted) {
            localStarted = true;
            localRefilledAt = now;
        }
        long refills = (now - localRefilledAt) / LOCAL_REFILL_TICKS;
        if (refills > 0) {
            localTokens = (int) Math.min(LOCAL_BURST, localTokens + refills);
            localRefilledAt += refills * LOCAL_REFILL_TICKS;
        }
        if (localTokens <= 0) return false;
        localTokens--;
        return true;
    }
}
