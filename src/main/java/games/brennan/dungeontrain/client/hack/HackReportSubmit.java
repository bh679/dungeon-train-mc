package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;

/**
 * A "Hack" answer to the bug question is also a hack report. On {@code /bug} and the death screen it opens the
 * hack report form ({@link HackReportForm}), which reports; only the tribute TV, which can't open it, reports
 * the bug note at once here. The bug path still ships its logs as before ({@link BugLogReporter}).
 */
public final class HackReportSubmit {

    /** The bug question's hack option label. */
    public static final String HACK_OPTION = games.brennan.dungeontrain.hack.HackReports.HACK_OPTION;

    private HackReportSubmit() {}

    /**
     * The death screen's own submit of the bug question. Where it can open the hack form ({@code opensForm}),
     * a "Hack Report" answer sends nothing here (the form reports); on the tribute TV it reports at once.
     */
    public static void onDeathScreenSubmit(SurveyQuestionPayload.Entry e, int score, String comment, boolean opensForm) {
        HackReportPacket p = packetFor(e, score, comment, opensForm);
        if (p != null) DungeonTrainNet.sendToServer(p);
    }

    /** The packet a death-screen submit sends at once, or null (not a hack answer, or the form reports). */
    static HackReportPacket packetFor(SurveyQuestionPayload.Entry e, int score, String comment, boolean opensForm) {
        if (opensForm || !HackReportForm.isHackPick(e, score)) return null;
        return new HackReportPacket("other", comment == null ? "" : comment, "", "", "death", HackReportPacket.HELD);
    }

    /** Whether {@code score} picks the bug question's "Hack" option. */
    public static boolean isHackAnswer(SurveyQuestionPayload.Entry e, int score) {
        int idx = score - e.scaleMin();
        return idx >= 0 && idx < e.options().size() && HACK_OPTION.equalsIgnoreCase(e.options().get(idx));
    }
}
