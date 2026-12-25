package games.brennan.dungeontrain.portal.tribute;

/**
 * Whether the world about to be created is for a visit to the tribute room straight from the main menu.
 * Published by the title screen's chest button, taken once by {@code WorldLifecycleEvents} and honoured
 * only for a brand-new world, so a value left over from a cancelled launch never sends the player of an
 * existing save to their room.
 *
 * <p>Free of client-only imports: the server side of an integrated game reads it.</p>
 */
public final class PendingMenuVisit {

    private static volatile boolean pending;

    private PendingMenuVisit() {}

    /** The next new world opens in the tribute room (or, with {@code false}, does not). */
    public static void set(boolean menuVisit) {
        pending = menuVisit;
    }

    /** The published answer; clears the holder. */
    public static boolean take() {
        boolean taken = pending;
        pending = false;
        return taken;
    }
}
