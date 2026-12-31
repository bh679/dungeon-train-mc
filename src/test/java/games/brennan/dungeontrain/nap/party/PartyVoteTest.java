package games.brennan.dungeontrain.nap.party;

import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.nap.party.PartySave.Button;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PartyVoteTest {

    private static final UUID SAM = new UUID(0, 1), ALEX = new UUID(0, 2), ROBIN = new UUID(0, 3);
    private static final int END = PartyVote.ANSWER_TICKS;

    private static Map<UUID, Boolean> ready(boolean alex, boolean robin) {
        return Map.of(SAM, true, ALEX, alex, ROBIN, robin);
    }

    private static final Map<UUID, Boolean> NEITHER = ready(false, false);

    private static PartyVote waiting() {
        return PartyVote.start().requestSleep(NEITHER).askAll(NEITHER, 0);
    }

    @Test
    @DisplayName("the button goes Request Sleep, Main Menu & Kill, Cancel, and Save All whenever everyone is ready")
    void buttons() {
        PartyVote vote = PartyVote.start();
        assertEquals(Button.REQUEST_SLEEP, vote.button(NEITHER));
        assertEquals(Button.SAVE_ALL, vote.button(ready(true, true)));
        vote = vote.requestSleep(NEITHER);
        assertEquals(Button.LEAVE_BEHIND, vote.button(NEITHER));
        assertEquals(Answer.SLEEP_ASKED, vote.answerOf(ALEX));
        assertEquals(Button.CANCEL, vote.askAll(NEITHER, 0).button(NEITHER));
    }

    @Test
    @DisplayName("it goes ahead only when everyone who would die said yes")
    void allYes() {
        PartyVote vote = waiting().answer(ALEX, true);
        assertFalse(vote.goesAhead(NEITHER));
        assertTrue(vote.answer(ROBIN, true).goesAhead(NEITHER));
    }

    @Test
    @DisplayName("no answer in two minutes is a yes")
    void silence() {
        assertFalse(waiting().tick(NEITHER, END - 1).goesAhead(NEITHER));
        assertTrue(waiting().tick(NEITHER, END).goesAhead(NEITHER));
        assertEquals(120, waiting().secondsLeft(ALEX, 0));
        assertEquals(1, waiting().secondsLeft(ALEX, END - 1));
    }

    @Test
    @DisplayName("one no ends it at Request Sleep, and answers already given stay listed")
    void oneNo() {
        PartyVote vote = waiting().answer(ALEX, true).answer(ROBIN, false);
        assertEquals(Button.REQUEST_SLEEP, vote.button(NEITHER));
        assertEquals(Answer.YES, vote.answerOf(ALEX));
        assertEquals(Answer.NO, vote.answerOf(ROBIN));
        assertFalse(vote.goesAhead(NEITHER));
        PartyVote again = vote.requestSleep(NEITHER);
        assertEquals(Answer.NO, again.answerOf(ROBIN));
    }

    @Test
    @DisplayName("an old yes never counts for a new request")
    void oldYes() {
        PartyVote vote = waiting().answer(ALEX, true).answer(ROBIN, false).requestSleep(NEITHER).askAll(NEITHER, 500);
        assertEquals(Answer.ASKED, vote.answerOf(ALEX));
        assertFalse(vote.goesAhead(NEITHER));
    }

    @Test
    @DisplayName("getting safe needs no answer; no longer being safe is asked with its own two minutes")
    void readinessChanges() {
        PartyVote vote = waiting().tick(ready(true, false), 100);
        assertEquals(Answer.NONE, vote.answerOf(ALEX));
        assertTrue(vote.answer(ROBIN, true).goesAhead(ready(true, false)));
        vote = vote.tick(NEITHER, 1000);
        assertEquals(Answer.ASKED, vote.answerOf(ALEX));
        assertFalse(vote.tick(NEITHER, END).goesAhead(NEITHER));
        assertTrue(vote.tick(NEITHER, 1000 + END).goesAhead(NEITHER));
    }

    @Test
    @DisplayName("everyone safe while waiting goes ahead with nobody left behind")
    void allSafe() {
        assertTrue(waiting().tick(ready(true, true), 5).goesAhead(ready(true, true)));
        assertTrue(PartyVote.notReady(ready(true, true)).isEmpty());
    }

    @Test
    @DisplayName("Cancel goes back to Main Menu & Kill and nothing goes ahead")
    void cancel() {
        PartyVote vote = waiting().cancel();
        assertEquals(Button.LEAVE_BEHIND, vote.button(NEITHER));
        assertEquals(Answer.NONE, vote.answerOf(ALEX));
        assertFalse(vote.tick(NEITHER, END * 2).goesAhead(NEITHER));
    }

    @Test
    @DisplayName("an answer nobody asked for, or a second one, changes nothing")
    void strayAnswers() {
        PartyVote start = PartyVote.start();
        assertSame(start, start.answer(ALEX, true));
        PartyVote yes = waiting().answer(ALEX, true);
        assertSame(yes, yes.answer(ALEX, false));
        assertSame(yes, yes.answer(SAM, false));
    }

    @Test
    @DisplayName("a player who leaves is not waited for")
    void left() {
        PartyVote vote = waiting().answer(ALEX, true).tick(Map.of(SAM, true, ALEX, false), 10);
        assertTrue(vote.goesAhead(Map.of(SAM, true, ALEX, false)));
    }
}
