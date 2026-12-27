package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * The bug question's "Hack Report" answer opens the hack report form ({@link HackReportFlowScreen}) instead of
 * sending a bare report: from {@code /bug} ({@code SurveyScreenHackReportButtonMixin}) and from the death
 * screen's bug page. While that answer is picked, the form's action button reads "Report Hack" ({@link #LABEL_KEY}).
 * The note already typed fills the form's comment box. Client thread only.
 */
public final class HackReportForm {

    /** The action button's label while "Hack Report" is picked. */
    public static final String LABEL_KEY = "gui.dungeontrain.hack_report.open_form";

    private HackReportForm() {}

    public static Component label() {
        return Component.translatable(LABEL_KEY);
    }

    /** Whether {@code score} picks the bug question's "Hack Report" option. */
    public static boolean isHackPick(SurveyQuestionPayload.Entry e, int score) {
        return e != null && BugLogReporter.BUG_REPORT_ID.equals(e.id()) && HackReportSubmit.isHackAnswer(e, score);
    }

    /** Opens the hack report form over {@code parent} (which it returns to); see {@link #screen}. */
    public static void open(Screen parent, String note, String source, List<Integer> slots) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        mc.setScreen(screen(parent, note, source, slots));
    }

    /**
     * The hack report form over {@code parent}, asking what kind of hack first, its comment box holding
     * {@code note}, its report sent with {@code source} ("bug" or "death"); {@code slots} start ticked in its item picker. For a caller's own setScreen.
     */
    public static Screen screen(Screen parent, String note, String source, List<Integer> slots) {
        return HackReportFlowScreen.screen(parent, "", note == null ? "" : note, source, slots);
    }
}
