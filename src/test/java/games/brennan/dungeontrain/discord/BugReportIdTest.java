package games.brennan.dungeontrain.discord;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BugReportIdTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final List<String> OPTIONS = List.of("Train Vanished", "Lag", "Hack Report", "Other", "No");

    @AfterEach
    void reset() {
        BugReportIdPairing.clear();
        SurveyAnswerReportId.end();
    }

    @Test
    void generatedIdsAreEightMixedCrockfordChars() {
        for (int i = 0; i < 2000; i++) {
            String id = BugReportId.generate();
            assertEquals(8, id.length(), id);
            assertTrue(BugReportId.isValid(id), id);
            assertTrue(id.chars().anyMatch(Character::isDigit), id);
            assertTrue(id.chars().anyMatch(Character::isLetter), id);
            assertFalse(id.matches(".*[ILOU].*"), id);
        }
    }

    @Test
    void validRejectsOtherShapes() {
        assertTrue(BugReportId.isValid("7K3QX9MD"));
        assertFalse(BugReportId.isValid("ABCDEFGH"));   // no digit
        assertFalse(BugReportId.isValid("12345678"));   // no letter
        assertFalse(BugReportId.isValid("7K3QX9M"));    // short
        assertFalse(BugReportId.isValid("7k3qx9md"));   // lower case
        assertFalse(BugReportId.isValid("7K3QX9MI"));   // I is not Crockford
        assertFalse(BugReportId.isValid(UUID.randomUUID().toString()));
        assertFalse(BugReportId.isValid(null));
    }

    @Test
    void surveyAnswerAndItsLogsShareOneId() {
        String survey = BugReportIdPairing.answer(A, 1000, () -> "1AAAAAAA");
        String logs = BugReportIdPairing.logs(A, 4000, () -> "2BBBBBBB");
        assertEquals("1AAAAAAA", survey);
        assertEquals(survey, logs);
        assertNull(BugReportIdPairing.pending(A));
    }

    @Test
    void logsWithNoAnswerGetTheirOwnIdAndLeaveNothing() {
        // e.g. the lag prompt's own upload: it must not hand its id to a bug answer a minute later.
        assertEquals("1AAAAAAA", BugReportIdPairing.logs(A, 1000, () -> "1AAAAAAA"));
        assertNull(BugReportIdPairing.pending(A));
        assertEquals("2BBBBBBB", BugReportIdPairing.answer(A, 2000, () -> "2BBBBBBB"));
    }

    @Test
    void lateLogsAndNewerAnswersGetFreshIds() {
        BugReportIdPairing.answer(A, 1000, () -> "1AAAAAAA");
        BugReportIdPairing.answer(A, 2000, () -> "2BBBBBBB"); // replaces the unclaimed one
        assertEquals("2BBBBBBB", BugReportIdPairing.logs(A, 3000, () -> "3CCCCCCC"));
        BugReportIdPairing.answer(A, 4000, () -> "4DDDDDDD");
        long late = 4000 + BugReportIdPairing.WINDOW_MS + 1;
        assertEquals("5EEEEEEE", BugReportIdPairing.logs(A, late, () -> "5EEEEEEE"));
        assertEquals("6FFFFFFF", BugReportIdPairing.logs(A, late + 1, () -> "6FFFFFFF"), "claimed once only");
    }

    @Test
    void onlyLogUploadingBugAnswersGetAnId() {
        String q = games.brennan.dungeontrain.hack.HackReports.BUG_REPORT_ID;
        assertTrue(SurveyAnswerReportId.sendsLogs(q, OPTIONS, 0));
        assertTrue(SurveyAnswerReportId.sendsLogs(q, OPTIONS, 1));
        assertTrue(SurveyAnswerReportId.sendsLogs(q, OPTIONS, 3));
        assertFalse(SurveyAnswerReportId.sendsLogs(q, OPTIONS, 2)); // Hack Report
        assertFalse(SurveyAnswerReportId.sendsLogs(q, OPTIONS, 4)); // No
        assertFalse(SurveyAnswerReportId.sendsLogs(q, OPTIONS, 9));
        assertFalse(SurveyAnswerReportId.sendsLogs("discordpresence:recommend", OPTIONS, 0));
    }

    @Test
    void footerCarriesTheIdOnlyDuringABugAnswer() {
        String q = games.brennan.dungeontrain.hack.HackReports.BUG_REPORT_ID;
        assertEquals("DT 1.0", SurveyAnswerReportId.appendTo("DT 1.0"));
        SurveyAnswerReportId.begin(A, q, OPTIONS, 3);
        String id = SurveyAnswerReportId.current();
        assertTrue(BugReportId.isValid(id));
        assertEquals("DT 1.0 · " + id, SurveyAnswerReportId.appendTo("DT 1.0"));
        SurveyAnswerReportId.end();
        assertEquals("DT 1.0", SurveyAnswerReportId.appendTo("DT 1.0"));
        // The logs that follow pick up the same id.
        assertEquals(id, BugReportIdPairing.forLogs(A));
        SurveyAnswerReportId.begin(A, q, OPTIONS, 4); // "No"
        assertNull(SurveyAnswerReportId.current());
    }

    @Test
    void logsPostShowsTheIdInItsOwnCodeBlock() {
        assertEquals("🐛 Bug report — **Other**\n```\n7K3QX9MD\n```", BugReportSink.headline("7K3QX9MD", "Other"));
        assertEquals("🐛 Bug report — **Lag**", BugReportSink.headline(null, "Lag"));
        assertNotEquals(BugReportSink.headline("7K3QX9MD", "Lag"), BugReportSink.headline(null, "Lag"));
    }
}
