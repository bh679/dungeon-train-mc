package games.brennan.dungeontrain.client.hack;

import games.brennan.dungeontrain.client.hack.HackReportFlow.Step;
import games.brennan.dungeontrain.hack.HackFound;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class HackReportFlowTest {

    private static HackReportFlow fresh() {
        return HackReportFlow.start("", "", "command", HackReportFlow.NO_SLOTS);
    }

    @Test
    @DisplayName("A hacked item found on a drifting carriage or an echo asks When, then the comment")
    void carriageAndEchoAskWhen() {
        for (String how : new String[] {HackFound.CARRIAGE, HackFound.ECHO}) {
            HackReportFlow f = fresh().withCategory("item").withFound(how);
            assertEquals(Step.FOUND, f.next(Step.CATEGORY));
            assertEquals(Step.WHEN, f.next(Step.FOUND));
            assertEquals(Step.COMMENT, f.next(Step.WHEN));
            assertNull(f.next(Step.COMMENT));
            assertEquals(Step.WHEN, f.prev(Step.COMMENT, true));
        }
    }

    @Test
    @DisplayName("Dupe, Command and Other skip When")
    void dupeAndCommandSkipWhen() {
        for (String how : new String[] {"dupe", "command", "other"}) {
            HackReportFlow f = fresh().withCategory("item").withFound(how);
            assertEquals(Step.COMMENT, f.next(Step.FOUND));
            assertEquals(Step.FOUND, f.prev(Step.COMMENT, true));
        }
    }

    @Test
    @DisplayName("Anything but a hacked item goes straight to the comment")
    void otherCategoriesGoToComment() {
        HackReportFlow f = fresh().withCategory("player");
        assertEquals(Step.COMMENT, f.next(Step.CATEGORY));
        assertEquals(Step.CATEGORY, f.prev(Step.COMMENT, true));
        assertEquals(Step.COMMENT, f.first(false));
    }

    @Test
    @DisplayName("Every step needs its answer; a blank comment never sends")
    void answersRequired() {
        HackReportFlow f = fresh();
        assertFalse(f.answered(Step.CATEGORY));
        f = f.withCategory("item");
        assertTrue(f.answered(Step.CATEGORY));
        assertFalse(f.answered(Step.FOUND));
        f = f.withFound("echo");
        assertFalse(f.answered(Step.WHEN));
        f = f.withWhen("today");
        assertTrue(f.answered(Step.WHEN));
        assertFalse(f.withComment("   ").answered(Step.COMMENT));
        assertTrue(f.withComment("found it in a chest").answered(Step.COMMENT));
    }

    @Test
    @DisplayName("The chat prompt opens on How did you find it, and Back from there closes")
    void promptStartsAtFound() {
        HackReportFlow f = HackReportFlow.start("item", "", "prompt", List.of(7, 9));
        assertEquals(Step.FOUND, f.first(false));
        assertNull(f.prev(Step.FOUND, false));
        assertEquals(List.of(7, 9), f.withFound("echo").withComment("x").slots());
    }

    @Test
    @DisplayName("Changing the answer drops answers that no longer apply")
    void changingAnswersResets() {
        HackReportFlow f = fresh().withCategory("item").withFound("echo").withWhen("today").withComment("note");
        assertEquals("", f.withFound("dupe").when());
        HackReportFlow other = f.withCategory("dupe");
        assertEquals("", other.found());
        assertEquals("note", other.comment());
        assertEquals("", fresh().withCategory("item").withFound("bogus").found());
    }
}
