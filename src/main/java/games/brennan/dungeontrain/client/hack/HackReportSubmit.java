package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.command.ReportHackCommand;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.HackReportPacket;

/**
 * Turns a submitted form into a hack report ({@link HackReportPacket}): the {@code /reporthack} form, or a
 * "Hack" answer to the bug question from {@code /bug} or the death screen. The bug path still ships its logs
 * as before ({@link BugLogReporter}); this only adds the report.
 */
public final class HackReportSubmit {

    /** The bug question's hack option label. */
    public static final String HACK_OPTION = games.brennan.dungeontrain.hack.HackReports.HACK_OPTION;

    private HackReportSubmit() {}

    /** DP survey screen submit ({@code /reporthack}, {@code /bug}). */
    public static void onSurveySubmit(SurveyQuestionPayload.Entry e, int score, String comment) {
        HackReportPacket p = packetFor(e, score, comment, "bug", System.currentTimeMillis());
        if (p != null) DungeonTrainNet.sendToServer(p);
    }

    /** The death screen's own submit of the bug question. */
    public static void onDeathScreenSubmit(SurveyQuestionPayload.Entry e, int score, String comment) {
        if (e == null || !BugLogReporter.BUG_REPORT_ID.equals(e.id())) return;
        HackReportPacket p = packetFor(e, score, comment, "death", System.currentTimeMillis());
        if (p != null) DungeonTrainNet.sendToServer(p);
    }

    /** The packet a submit means, or null when it is not a hack report. */
    static HackReportPacket packetFor(SurveyQuestionPayload.Entry e, int score, String comment, String bugSource, long now) {
        if (e == null) return null;
        String text = comment == null ? "" : comment;
        if (ReportHackCommand.HACK_REPORT_ID.equals(e.id())) {
            int slot = HackReportHandoff.takeSlot(now);
            int idx = score - e.scaleMin();
            return new HackReportPacket(ReportHackCommand.category(idx), text,
                slot >= 0 ? "prompt" : "command", slot >= 0 ? slot : HackReportPacket.HELD);
        }
        if (BugLogReporter.BUG_REPORT_ID.equals(e.id()) && isHackAnswer(e, score)) {
            return new HackReportPacket("other", text, bugSource, HackReportPacket.HELD);
        }
        return null;
    }

    /** Whether {@code score} picks the bug question's "Hack" option. */
    public static boolean isHackAnswer(SurveyQuestionPayload.Entry e, int score) {
        int idx = score - e.scaleMin();
        return idx >= 0 && idx < e.options().size() && HACK_OPTION.equalsIgnoreCase(e.options().get(idx));
    }
}
