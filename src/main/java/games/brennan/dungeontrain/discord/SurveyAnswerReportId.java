package games.brennan.dungeontrain.discord;

import games.brennan.dungeontrain.hack.HackReports;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.UUID;

/**
 * Carries the bug-report id of the survey answer Discord Presence is recording right now, so DT's survey
 * footer ({@code surveyEmbedFooter}, called on the same thread inside {@code SurveyManager.record}) can add
 * it. Set by {@code SurveyManagerReportIdMixin} at the head of {@code record} and cleared at its return.
 * Only an answer that sends logs gets one: DT's bug question, not "No", not "Hack Report".
 */
public final class SurveyAnswerReportId {

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private SurveyAnswerReportId() {}

    /** Whether choice {@code score} of {@code questionId} is a bug answer that uploads logs. */
    public static boolean sendsLogs(String questionId, @Nullable List<String> options, int score) {
        if (!HackReports.BUG_REPORT_ID.equals(questionId) || options == null) return false;
        if (score < 0 || score >= options.size()) return false;
        String label = options.get(score);
        return !"No".equalsIgnoreCase(label) && !HackReports.HACK_OPTION.equalsIgnoreCase(label);
    }

    /** Start of a recorded answer: pair an id with its coming logs when it sends logs, else clear. */
    public static void begin(UUID player, String questionId, @Nullable List<String> options, int score) {
        if (sendsLogs(questionId, options, score)) {
            CURRENT.set(BugReportIdPairing.forSurveyAnswer(player));
        } else {
            CURRENT.remove();
        }
    }

    public static void end() {
        CURRENT.remove();
    }

    /** The id of the answer being recorded on this thread, or null. */
    @Nullable
    public static String current() {
        return CURRENT.get();
    }

    /** {@code tag} with the current id appended ({@code "… · 7K3QX9MD"}), or {@code tag} unchanged. */
    public static String appendTo(@Nullable String tag) {
        String id = current();
        String base = tag == null ? "" : tag;
        if (id == null) return base;
        return base.isBlank() ? id : base + " · " + id;
    }
}
