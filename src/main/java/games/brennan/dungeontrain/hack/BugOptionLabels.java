package games.brennan.dungeontrain.hack;

import games.brennan.discordpresence.survey.SurveyKeys;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * Labels for DT's bug question, looked up by the option's name rather than its position.
 *
 * <p>Discord Presence keys each choice by index ({@code ….bug_report.option.N}), and DP's own en_us/zh_cn
 * ship those index keys with DT's original order. Any reorder of {@code dp_surveys/bug_report.json} would
 * show DP's stale labels on the wrong buttons. DT owns the {@code ….bug_report.opt.<slug>} keys outright,
 * so the order can change freely. Every other question keeps DP's index keys.</p>
 */
public final class BugOptionLabels {

    private BugOptionLabels() {}

    /** {@code "Hack Report"} → {@code discordpresence.survey.q.bug_report.opt.hack_report}. */
    public static String key(String label) {
        String slug = (label == null ? "" : label).trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_")
            .replaceAll("^_+|_+$", "");
        return SurveyKeys.promptKey(HackReports.BUG_REPORT_ID) + ".opt." + slug;
    }

    /** The label for choice {@code index} of {@code questionId}: named key for DT's bug question, DP's index key otherwise. */
    public static Component component(String questionId, int index, String label) {
        String k = HackReports.BUG_REPORT_ID.equals(questionId) ? key(label) : SurveyKeys.optionKey(questionId, index);
        return Component.translatableWithFallback(k, label);
    }
}
