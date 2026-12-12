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

    /**
     * DP survey screen submit ({@code /reporthack}, {@code /bug}). "Hacked item" on the {@code /reporthack} form
     * opens the item picker ({@link HackReportPickerScreen}) instead of sending at once. A "Hack Report" answer
     * on {@code /bug} sends nothing here: it opens the hack form ({@link HackReportForm}), which reports.
     */
    public static void onSurveySubmit(SurveyQuestionPayload.Entry e, int score, String comment) {
        long now = System.currentTimeMillis();
        if (opensPicker(e, score)) {
            int slot = HackReportHandoff.takeSlot(now);
            HackReportPickerScreen.open(PICKER_CATEGORY, comment == null ? "" : comment,
                slot >= 0 ? "prompt" : HackReportHandoff.takeSource("command", now), slot);
            return;
        }
        if (HackReportForm.isHackPick(e, score)) return;
        HackReportPacket p = packetFor(e, score, comment, "bug", now);
        if (p != null) DungeonTrainNet.sendToServer(p);
    }

    /** The category whose submit opens the picker. */
    static final String PICKER_CATEGORY = "item";

    /** Whether {@code score} on the {@code /reporthack} form is "Hacked item". */
    static boolean opensPicker(SurveyQuestionPayload.Entry e, int score) {
        return e != null && ReportHackCommand.HACK_REPORT_ID.equals(e.id())
            && PICKER_CATEGORY.equals(ReportHackCommand.category(score - e.scaleMin()));
    }

    /**
     * The death screen's own submit of the bug question. Where it can open the hack form ({@code opensForm}),
     * a "Hack Report" answer sends nothing here (the form reports); on the tribute TV it reports at once.
     */
    public static void onDeathScreenSubmit(SurveyQuestionPayload.Entry e, int score, String comment, boolean opensForm) {
        if (e == null || !BugLogReporter.BUG_REPORT_ID.equals(e.id())) return;
        if (opensForm && HackReportForm.isHackPick(e, score)) return;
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
            String source = HackReportHandoff.takeSource("command", now);
            return new HackReportPacket(ReportHackCommand.category(idx), text,
                slot >= 0 ? "prompt" : source, slot >= 0 ? slot : HackReportPacket.HELD);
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
