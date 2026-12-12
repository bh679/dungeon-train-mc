package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * A "Hack" answer to the bug question ({@code /bug} or the death screen) opens the hack report form
 * ({@link HackReportFlowScreen}) with the bug note filled in, so the report says what kind of hack, how a hacked
 * item was found, and what happened, like every other report. The bug path still ships its logs as before
 * ({@link BugLogReporter}); this only adds the report.
 */
public final class HackReportSubmit {

    /** The bug question's hack option label. */
    public static final String HACK_OPTION = games.brennan.dungeontrain.hack.HackReports.HACK_OPTION;

    private HackReportSubmit() {}

    /** DP survey screen submit ({@code /bug}): a "Hack" answer opens the report form over the game. */
    public static void onSurveySubmit(SurveyQuestionPayload.Entry e, int score, String comment) {
        if (opensForm(e, score)) HackReportFlowScreen.open(null, "", comment, "bug", HackReportFlow.NO_SLOT);
    }

    /** The death screen's own submit of the bug question: the form opens over it and returns to it. */
    public static void onDeathScreenSubmit(SurveyQuestionPayload.Entry e, int score, String comment) {
        if (!opensForm(e, score)) return;
        Screen death = Minecraft.getInstance().screen;
        HackReportFlowScreen.open(death, "", comment, "death", HackReportFlow.NO_SLOT);
    }

    /** Whether this submit is a "Hack" answer to the bug question. */
    static boolean opensForm(SurveyQuestionPayload.Entry e, int score) {
        return e != null && BugLogReporter.BUG_REPORT_ID.equals(e.id()) && isHackAnswer(e, score);
    }

    /** Whether {@code score} picks the bug question's "Hack" option. */
    public static boolean isHackAnswer(SurveyQuestionPayload.Entry e, int score) {
        int idx = score - e.scaleMin();
        return idx >= 0 && idx < e.options().size() && HACK_OPTION.equalsIgnoreCase(e.options().get(idx));
    }
}
