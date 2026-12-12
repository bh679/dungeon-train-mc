package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.client.SurveyScreen;
import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.command.ReportHackCommand;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The bug question's "Hack Report" answer opens the hack-report form ({@code /reporthack}'s question) instead of
 * sending a bare report: from {@code /bug} ({@code SurveyScreenHackReportButtonMixin}) and from the death
 * screen's bug page. While that answer is picked, the form's action button reads "Report Hack" ({@link #LABEL}).
 * The note already typed is carried into the hack form's note box ({@link HackReportHandoff#takeNote}).
 *
 * <p>Opened client side, the same question {@code /reporthack} sends; DP's server ignores its answer (unknown
 * id) and the report travels on {@code HackReportPacket} from {@link HackReportSubmit}. Client thread only.</p>
 */
public final class HackReportForm {

    /** The action button's label while "Hack Report" is picked. */
    public static final String LABEL_KEY = "gui.dungeontrain.hack_report.open_form";
    /** The hack form's note-box hint ("Explain how you got it?"), set by {@code SurveyScreenLagPreselectMixin}. */
    public static final String NOTE_HINT_KEY = "gui.dungeontrain.hack_report.note_hint";

    private HackReportForm() {}

    public static Component label() {
        return Component.translatable(LABEL_KEY);
    }

    /** Whether {@code score} picks the bug question's "Hack Report" option. */
    public static boolean isHackPick(SurveyQuestionPayload.Entry e, int score) {
        return e != null && BugLogReporter.BUG_REPORT_ID.equals(e.id()) && HackReportSubmit.isHackAnswer(e, score);
    }

    /** Opens the hack-report form over {@code parent} (which it returns to); see {@link #screen}. */
    public static void open(Screen parent, String note, String source) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.setScreen(screen(parent, note, source));
    }

    /**
     * The hack-report form over {@code parent}, its note box to be set to {@code note}, its report sent with
     * {@code source} ("bug" or "death"); for a caller's own setScreen.
     */
    public static Screen screen(Screen parent, String note, String source) {
        HackReportHandoff.armNote(note, source, System.currentTimeMillis());
        return new SurveyScreen(parent, List.of(ReportHackCommand.entry()));
    }

    /**
     * Whether a survey screen holds only the hack-report form. Finishing it must not clear DP's survey state
     * ({@code SurveyClientState}): that list is the death screen's and {@code /feedback}'s, not this form's.
     */
    public static boolean isHackFormOnly(List<SurveyQuestionPayload.Entry> questions) {
        return questions != null && questions.size() == 1
            && ReportHackCommand.HACK_REPORT_ID.equals(questions.get(0).id());
    }
}
