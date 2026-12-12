package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.command.ReportHackCommand;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackReportSubmitTest {

    private static final SurveyQuestionPayload.Entry BUG = new SurveyQuestionPayload.Entry(
        BugLogReporter.BUG_REPORT_ID, "Did you face any bugs in this run?", 0, 4, true,
        List.of("Train Vanished", "Lag", "Hack Report", "Other", "No"));

    @Test
    void onlyTheBugQuestionsHackAnswerOpensTheForm() {
        assertTrue(HackReportSubmit.opensForm(BUG, 2));
        assertFalse(HackReportSubmit.opensForm(BUG, 1));
        assertFalse(HackReportSubmit.opensForm(BUG, 3));
        assertFalse(HackReportSubmit.opensForm(BUG, 4));
        assertFalse(HackReportSubmit.opensForm(null, 2));
        SurveyQuestionPayload.Entry other = new SurveyQuestionPayload.Entry("dungeontrain:nps", "?", 0, 4, true, BUG.options());
        assertFalse(HackReportSubmit.opensForm(other, 2));
    }

    @Test
    void categoryOutOfRangeIsOther() {
        assertEquals("other", ReportHackCommand.category(-1));
        assertEquals("other", ReportHackCommand.category(9));
        assertEquals(ReportHackCommand.OPTIONS.size(), ReportHackCommand.CATEGORIES.size());
    }
}
