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
        String survey = BugReportIdPairing.take(A, true, 1000, () -> "1AAAAAAA");
        String logs = BugReportIdPairing.take(A, false, 4000, () -> "2BBBBBBB");
        assertEquals("1AAAAAAA", survey);
        assertEquals(survey, logs);
        assertNull(BugReportIdPairing.pending(A));
    }

    @Test
    void logsFirstAlsoPair() {
        String logs = BugReportIdPairing.take(A, false, 1000, () -> "1AAAAAAA");
        assertEquals(logs, BugReportIdPairing.take(A, true, 2000, () -> "2BBBBBBB"));
    }

    @Test
    void secondAnswerOrLateLogsGetAFreshId() {
        BugReportIdPairing.take(A, true, 1000, () -> "1AAAAAAA");
        assertEquals("2BBBBBBB", BugReportIdPairing.take(A, true, 2000, () -> "2BBBBBBB"));
        long late = 2000 + BugReportIdPairing.WINDOW_MS + 1;
        assertEquals("3CCCCCCC", BugReportIdPairing.take(A, false, late, () -> "3CCCCCCC"));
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
