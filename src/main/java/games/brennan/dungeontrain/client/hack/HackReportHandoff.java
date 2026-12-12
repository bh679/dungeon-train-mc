package games.brennan.dungeontrain.client.hack;

/**
 * What the hack prompt's [Report with info] hands to the {@code /reporthack} form it opens: the inventory slot
 * of the item it was about. {@code SurveyScreenLagPreselectMixin} takes the pre-select when the form lays out
 * (so it opens on "Hacked item"), and {@link HackReportSubmit} takes the slot when it is submitted. Both are
 * one-shot, expire, and are dropped on logout, so a later manual {@code /reporthack} inherits nothing.
 * Client thread only; the {@code now} arguments keep it testable.
 */
public final class HackReportHandoff {

    static final long TTL_MS = 10L * 60L * 1000L;
    static final long OPEN_WINDOW_MS = 60_000L;
    private static final long NONE = -1;

    private static long armedAt = NONE;
    private static int slot;
    private static boolean preselectTaken;

    private HackReportHandoff() {}

    static void arm(int slot, long now) {
        HackReportHandoff.slot = slot;
        armedAt = now;
        preselectTaken = false;
    }

    /** Whether the hack form opening now should start on "Hacked item". True at most once per arm. */
    public static boolean takePreselect(long now) {
        if (armedAt == NONE || preselectTaken || now - armedAt > OPEN_WINDOW_MS) return false;
        preselectTaken = true;
        return true;
    }

    /** The prompted slot for a form submitted now, or -1. Ends the handoff. Only a form that took the pre-select. */
    static int takeSlot(long now) {
        if (armedAt == NONE || !preselectTaken || now - armedAt > TTL_MS) {
            clear();
            return -1;
        }
        int s = slot;
        clear();
        return s;
    }

    static void clear() {
        armedAt = NONE;
        preselectTaken = false;
    }
}
