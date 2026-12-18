package games.brennan.dungeontrain.client.perks.state;

/**
 * Client mirror of the local player's two perk balances (unlock points from advancements, active
 * points from cosmic apples), fed by {@link games.brennan.dungeontrain.perks.net.PerkBalancesPacket}.
 * Free of client-only imports, like {@link PerkClientState}; cleared with it on logout.
 */
public final class PerkClientBalances {

    private static volatile int unlockPoints;
    private static volatile int activePoints;
    private static volatile int revision;
    private static volatile boolean appleOpensSky;

    private PerkClientBalances() {}

    public static void apply(int unlock, int active, boolean opensSky) {
        appleOpensSky = opensSky;
        unlockPoints = Math.max(0, unlock);
        activePoints = Math.max(0, active);
        revision++;
    }

    public static void clear() {
        apply(0, 0, false);
    }

    public static int unlockPoints() {
        return unlockPoints;
    }

    public static int activePoints() {
        return activePoints;
    }

    /** Will the next cosmic apple open the sky (so eating it opens the crack)? */
    public static boolean appleOpensSky() {
        return appleOpensSky;
    }

    public static int revision() {
        return revision;
    }
}
