package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.command.ReportHackCommand;
import games.brennan.dungeontrain.net.HackReportPacket;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackReportSubmitTest {

    private static final SurveyQuestionPayload.Entry BUG = new SurveyQuestionPayload.Entry(
        BugLogReporter.BUG_REPORT_ID, "Did you face any bugs in this run?", 0, 4, true,
        List.of("Train Vanished", "Lag", "Hack Report", "Other", "No"));

    @Test
    void onlyTheTvReportsAHackAnswerAtOnce() {
        assertNull(HackReportSubmit.packetFor(BUG, 2, "duped", true));
        HackReportPacket p = HackReportSubmit.packetFor(BUG, 2, "duped", false);
        assertNotNull(p);
        assertEquals("other", p.category());
        assertEquals("duped", p.comment());
        assertEquals("death", p.source());
        assertNull(HackReportSubmit.packetFor(BUG, 1, "lag", false));
        assertNull(HackReportSubmit.packetFor(null, 2, "", false));
    }

    @Test
    void hackPickIsOnlyTheBugQuestionsHackOption() {
        assertTrue(HackReportForm.isHackPick(BUG, 2));
        assertFalse(HackReportForm.isHackPick(BUG, 1));
        assertFalse(HackReportForm.isHackPick(BUG, -1));
        assertFalse(HackReportForm.isHackPick(
            new SurveyQuestionPayload.Entry("dungeontrain:nps", "?", 0, 4, true, BUG.options()), 2));
        assertFalse(HackReportForm.isHackPick(null, 2));
    }

    @Test
    void categoryOutOfRangeIsOther() {
        assertEquals("other", ReportHackCommand.category(-1));
        assertEquals("other", ReportHackCommand.category(9));
        assertEquals(ReportHackCommand.OPTIONS.size(), ReportHackCommand.CATEGORIES.size());
    }
}
