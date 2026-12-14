package games.brennan.dungeontrain.hack;

import java.util.List;

/**
 * A hacked-item report's answers to "How did you find it?" and, for a drifting carriage or an echo, "When?".
 * The tokens travel in {@code net.HackReportPacket} and on to the relay as {@code found} / {@code when}; the
 * relay keeps the same lists. Labels are translated under {@code screen.dungeontrain.hack_report.found.*} and
 * {@code screen.dungeontrain.hack_report.when.*}. Pure.
 */
public final class HackFound {

    public static final String CARRIAGE = "carriage";
    public static final String ECHO = "echo";
    /** None of the above: the comment that follows says how. */
    public static final String OTHER = "other";

    /** "How did you find it?", in the order the screen shows them. */
    public static final List<String> HOW = List.of("dupe", "command", CARRIAGE, ECHO, OTHER);
    /** "When?", in the order the screen shows them. */
    public static final List<String> WHEN = List.of("just_now", "session", "today", "before");

    private HackFound() {}

    /** Whether "When?" follows this answer: the ways the game keeps a record of. */
    public static boolean needsWhen(String how) {
        return CARRIAGE.equals(how) || ECHO.equals(how);
    }

    /** {@code how} if it is one of {@link #HOW}, else "". */
    public static String how(String how) {
        return how != null && HOW.contains(how) ? how : "";
    }

    /** {@code when} if it is one of {@link #WHEN} and {@code how} asks for it, else "". */
    public static String when(String how, String when) {
        return needsWhen(how(how)) && when != null && WHEN.contains(when) ? when : "";
    }
}
