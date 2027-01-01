package games.brennan.dungeontrain.player.restart;

import games.brennan.dungeontrain.nap.party.PartyRow.Answer;
import games.brennan.dungeontrain.nap.party.PartyVote;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The new train's question, by the bed save's rules: "ready" is back from their death. */
class RestartVoteTest {

    private static final UUID SAM = new UUID(0, 1), KIT = new UUID(0, 2);
    private static final Map<UUID, Boolean> KIT_IN_ROOM = Map.of(SAM, true, KIT, false);
    private static final Map<UUID, Boolean> ALL_BACK = Map.of(SAM, true, KIT, true);

    @Test
    @DisplayName("with everyone back from their death it goes ahead at once")
    void nobodyToAsk() {
        assertTrue(PartyVote.start().askAll(ALL_BACK, 0).goesAhead(ALL_BACK));
        assertFalse(PartyVote.start().goesAhead(ALL_BACK));
    }

    @Test
    @DisplayName("one not yet stops it, and the host can ask again")
    void notYet() {
        PartyVote vote = PartyVote.start().askAll(KIT_IN_ROOM, 0).answer(KIT, false);
        assertEquals(PartyVote.Phase.START, vote.phase());
        assertEquals(Answer.NO, vote.answerOf(KIT));
        assertFalse(vote.tick(KIT_IN_ROOM, PartyVote.ANSWER_TICKS).goesAhead(KIT_IN_ROOM));
        assertEquals(Answer.ASKED, vote.askAll(KIT_IN_ROOM, 10).answerOf(KIT));
    }

    @Test
    @DisplayName("a cancel takes the question back, and a late yes changes nothing")
    void cancelled() {
        PartyVote vote = PartyVote.start().askAll(KIT_IN_ROOM, 0).cancel().answer(KIT, true);
        assertFalse(vote.goesAhead(KIT_IN_ROOM));
        assertEquals(Answer.NONE, vote.answerOf(KIT));
    }

    @Test
    @DisplayName("leaving the room by themselves, or leaving the world, needs no answer")
    void noLongerOwed() {
        PartyVote asked = PartyVote.start().askAll(KIT_IN_ROOM, 0);
        assertTrue(asked.tick(ALL_BACK, 20).goesAhead(ALL_BACK));
        assertTrue(asked.tick(Map.of(SAM, true), 20).goesAhead(Map.of(SAM, true)));
    }

    @Test
    @DisplayName("no answer in two minutes is a yes")
    void silence() {
        PartyVote asked = PartyVote.start().askAll(KIT_IN_ROOM, 0);
        assertFalse(asked.tick(KIT_IN_ROOM, PartyVote.ANSWER_TICKS - 1).goesAhead(KIT_IN_ROOM));
        assertTrue(asked.tick(KIT_IN_ROOM, PartyVote.ANSWER_TICKS).goesAhead(KIT_IN_ROOM));
    }
}
