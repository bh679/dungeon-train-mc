package games.brennan.dungeontrain.client.hack;

import games.brennan.discordpresence.network.SurveyQuestionPayload;
import games.brennan.dungeontrain.client.BugLogReporter;
import games.brennan.dungeontrain.command.ReportHackCommand;
import games.brennan.dungeontrain.net.HackReportPacket;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackReportSubmitTest {

    private static final SurveyQuestionPayload.Entry BUG = new SurveyQuestionPayload.Entry(
        BugLogReporter.BUG_REPORT_ID, "Did you face any bugs in this run?", 0, 4, true,
        List.of("Train Vanished", "Lag", "Hack Report", "Other", "No"));

    @AfterEach
    void reset() {
        HackReportHandoff.clear();
    }

    @Test
    void hackFormMapsOptionToCategoryAndHeldItem() {
        HackReportPacket p = HackReportSubmit.packetFor(ReportHackCommand.entry(), 1, "duped it", "bug", 1000L);
        assertNotNull(p);
        assertEquals("dupe", p.category());
        assertEquals("command", p.source());
        assertEquals(HackReportPacket.HELD, p.slot());
        assertEquals("duped it", p.comment());
    }

    @Test
    void promptedFormCarriesThePromptedSlot() {
        HackReportHandoff.arm(7, 1000L);
        assertTrue(HackReportHandoff.takePreselect(1500L));
        HackReportPacket p = HackReportSubmit.packetFor(ReportHackCommand.entry(), 0, "", "bug", 2000L);
        assertEquals("item", p.category());
        assertEquals("prompt", p.source());
        assertEquals(7, p.slot());
        // one report per click
        assertEquals(HackReportPacket.HELD, HackReportSubmit.packetFor(ReportHackCommand.entry(), 0, "", "bug", 2100L).slot());
    }

    @Test
    void bugQuestionHackAnswerIsAReportOthersAreNot() {
        HackReportPacket p = HackReportSubmit.packetFor(BUG, 2, "x", "death", 0L);
        assertNotNull(p);
        assertEquals("death", p.source());
        assertEquals("other", p.category());
        assertNull(HackReportSubmit.packetFor(BUG, 1, "x", "bug", 0L));
        assertNull(HackReportSubmit.packetFor(BUG, 3, "x", "bug", 0L));
        assertNull(HackReportSubmit.packetFor(BUG, 4, "x", "bug", 0L));
    }

    @Test
    void preselectIsOneShotAndExpires() {
        HackReportHandoff.arm(2, 0L);
        assertFalse(HackReportHandoff.takePreselect(HackReportHandoff.OPEN_WINDOW_MS + 1));
        HackReportHandoff.arm(2, 0L);
        assertTrue(HackReportHandoff.takePreselect(10L));
        assertFalse(HackReportHandoff.takePreselect(20L));
    }

    @Test
    void bugFormNoteCarriesOnceAndExpires() {
        HackReportHandoff.armNote("it duped my sword", "death", 1000L);
        assertEquals("it duped my sword", HackReportHandoff.takeNote(1500L));
        assertEquals("", HackReportHandoff.takeNote(1600L));
        HackReportHandoff.armNote("late", "bug", 0L);
        assertEquals("", HackReportHandoff.takeNote(HackReportHandoff.OPEN_WINDOW_MS + 1));
        assertEquals("", HackReportHandoff.takeNote(0L));
    }

    @Test
    void formOpenedFromTheBugFormReportsWithItsSource() {
        HackReportHandoff.armNote("", "death", 1000L);
        HackReportHandoff.takeNote(1100L);
        assertEquals("death", HackReportSubmit.packetFor(ReportHackCommand.entry(), 1, "", "bug", 5000L).source());
        // one-shot: a later /reporthack is a command report again
        assertEquals("command", HackReportSubmit.packetFor(ReportHackCommand.entry(), 1, "", "bug", 6000L).source());
    }

    @Test
    void hackFormOnlyMeansTheSingleHackQuestion() {
        assertTrue(HackReportForm.isHackFormOnly(List.of(ReportHackCommand.entry())));
        assertFalse(HackReportForm.isHackFormOnly(List.of(BUG)));
        assertFalse(HackReportForm.isHackFormOnly(List.of(ReportHackCommand.entry(), BUG)));
    }

    @Test
    void hackPickIsOnlyTheBugQuestionsHackOption() {
        assertTrue(HackReportForm.isHackPick(BUG, 2));
        assertFalse(HackReportForm.isHackPick(BUG, 1));
        assertFalse(HackReportForm.isHackPick(BUG, -1));
        assertFalse(HackReportForm.isHackPick(ReportHackCommand.entry(), 2));
        assertFalse(HackReportForm.isHackPick(null, 2));
    }

    @Test
    void categoryOutOfRangeIsOther() {
        assertEquals("other", ReportHackCommand.category(-1));
        assertEquals("other", ReportHackCommand.category(9));
        assertEquals(ReportHackCommand.OPTIONS.size(), ReportHackCommand.CATEGORIES.size());
    }
}
