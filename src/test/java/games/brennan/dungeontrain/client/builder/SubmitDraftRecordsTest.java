package games.brennan.dungeontrain.client.builder;

import games.brennan.dungeontrain.builder.relay.SubmitNote;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Answers kept from a Submit for Review the relay has not confirmed (bug report HHDA39CY: a failed
 * submit lost the author's loot and description text).
 */
class SubmitDraftRecordsTest {

    private static final SubmitNote TYPED = new SubmitNote("lever opens the door", "two diamonds", "sits near the engine");
    private static final SubmitNote ON_RELAY = SubmitNote.of("older answer");

    @Test
    void savedAnswersWinOverTheRelays() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertEquals(TYPED, records.pick(7, ON_RELAY));
    }

    @Test
    void withoutSavedAnswersTheRelaysAreUsed() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertEquals(ON_RELAY, records.pick(8, ON_RELAY));
        assertEquals(SubmitNote.EMPTY, records.pick(8, null));
    }

    @Test
    void aFailedSubmitKeepsTheAnswers() {
        // The listing that follows a failed submit still shows the relay's old answers, unpublished.
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertSame(records, records.settled(7, ON_RELAY, false));
        assertSame(records, records.settled(7, SubmitNote.EMPTY, false));
    }

    @Test
    void theRelayHoldingTheAnswersDropsThem() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertNull(records.settled(7, TYPED, false).get(7));
    }

    @Test
    void aBuildOutForReviewDropsThem() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertNull(records.settled(7, ON_RELAY, true).get(7));
    }

    @Test
    void settlingABuildWithNoDraftChangesNothing() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertSame(records, records.settled(8, TYPED, true));
    }

    @Test
    void emptyAnswersSaveNothingAndClearWhatWasSaved() {
        assertSame(SubmitDraftRecords.EMPTY, SubmitDraftRecords.EMPTY.with(7, SubmitNote.EMPTY));
        assertEquals(0, SubmitDraftRecords.EMPTY.with(7, TYPED).with(7, SubmitNote.EMPTY).size());
    }

    @Test
    void badIdsSaveNothing() {
        assertSame(SubmitDraftRecords.EMPTY, SubmitDraftRecords.EMPTY.with(0, TYPED));
        assertSame(SubmitDraftRecords.EMPTY, SubmitDraftRecords.EMPTY.with(-3, TYPED));
    }

    @Test
    void savingTheSameAnswersAgainChangesNothing() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED);
        assertSame(records, records.with(7, TYPED));
    }

    @Test
    void pastTheCapTheOldestBuildGoes() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY;
        for (int id = 1; id <= SubmitDraftRecords.MAX_DRAFTS + 1; id++) records = records.with(id, TYPED);
        assertEquals(SubmitDraftRecords.MAX_DRAFTS, records.size());
        assertNull(records.get(1));
        assertEquals(TYPED, records.get(2));
        assertEquals(TYPED, records.get(SubmitDraftRecords.MAX_DRAFTS + 1));
    }

    @Test
    void savingAgainMakesABuildTheNewest() {
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY;
        for (int id = 1; id <= SubmitDraftRecords.MAX_DRAFTS; id++) records = records.with(id, TYPED);
        records = records.with(1, ON_RELAY).with(SubmitDraftRecords.MAX_DRAFTS + 1, TYPED);
        assertEquals(ON_RELAY, records.get(1));
        assertNull(records.get(2));
    }

    @Test
    void theFileRoundTrips() {
        SubmitNote awkward = new SubmitNote("say \"hi\"\nthen pull", "", "emoji \u2764 and a \\ slash");
        SubmitDraftRecords records = SubmitDraftRecords.EMPTY.with(7, TYPED).with(12, awkward);
        SubmitDraftRecords read = SubmitDraftRecords.parse(records.toJson());
        assertEquals(2, read.size());
        assertEquals(TYPED, read.get(7));
        assertEquals(awkward, read.get(12));
        assertEquals(records.toJson(), read.toJson());
    }

    @Test
    void aFileWithNoDraftsReadsAsEmpty() {
        assertEquals(0, SubmitDraftRecords.parse("{}").size());
        assertEquals(0, SubmitDraftRecords.parse("{\"drafts\":{}}").size());
    }

    @Test
    void aBrokenFileThrowsSoTheStoreCanStartEmpty() {
        assertThrows(RuntimeException.class, () -> SubmitDraftRecords.parse("[1,2"));
        assertThrows(RuntimeException.class, () -> SubmitDraftRecords.parse("[]"));
        assertThrows(RuntimeException.class, () -> SubmitDraftRecords.parse("{\"drafts\":{\"x\":{}}}"));
    }
}
