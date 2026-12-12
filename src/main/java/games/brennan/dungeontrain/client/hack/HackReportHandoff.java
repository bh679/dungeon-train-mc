package games.brennan.dungeontrain.client.hack;

/**
 * What the hack prompt's [Report with info] hands to the {@code /reporthack} form it opens: the inventory slot
 * of the item it was about. {@code SurveyScreenLagPreselectMixin} takes the pre-select when the form lays out
 * (so it opens on "Hacked item"), and {@link HackReportSubmit} takes the slot when it is submitted. Both are
 * one-shot, expire, and are dropped on logout, so a later manual {@code /reporthack} inherits nothing.
 * The bug form's "Report Hack" ({@link HackReportForm}) hands over its note and source the same way.
 * Client thread only; the {@code now} arguments keep it testable.
 */
public final class HackReportHandoff {

    static final long TTL_MS = 10L * 60L * 1000L;
    static final long OPEN_WINDOW_MS = 60_000L;
    private static final long NONE = -1;

    private static long armedAt = NONE;
    private static int slot;
    private static boolean preselectTaken;
    /** The note typed on the bug form before its "Report Hack" opened this form; one-shot. */
    private static String note;
    private static long noteAt = NONE;
    /** Where that bug form was ("bug" or "death"): the report's source when the hack form is submitted. */
    private static String source;
    private static long sourceAt = NONE;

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
            clearSlot();
            return -1;
        }
        int s = slot;
        clearSlot();
        return s;
    }

    /** Hands {@code text} to the hack form about to open from the bug form, for its note box. */
    static void armNote(String text, String from, long now) {
        note = text == null ? "" : text;
        noteAt = now;
        source = from;
        sourceAt = now;
    }

    /** The bug form's source for a hack form submitted now, or {@code fallback}. Ends it. */
    static String takeSource(String fallback, long now) {
        String s = source == null || sourceAt == NONE || now - sourceAt > TTL_MS ? fallback : source;
        source = null;
        sourceAt = NONE;
        return s;
    }

    /** The bug form's note for a hack form opening now, or "". One-shot, expires like the pre-select. */
    public static String takeNote(long now) {
        String n = noteAt == NONE || now - noteAt > OPEN_WINDOW_MS || note == null ? "" : note;
        note = null;
        noteAt = NONE;
        return n;
    }

    /** The hack form closed (sent or skipped): a later {@code /reporthack} inherits no source. */
    public static void dropSource() {
        source = null;
        sourceAt = NONE;
    }

    private static void clearSlot() {
        armedAt = NONE;
        preselectTaken = false;
    }

    static void clear() {
        clearSlot();
        note = null;
        noteAt = NONE;
        source = null;
        sourceAt = NONE;
    }
}
