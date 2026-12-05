package games.brennan.dungeontrain.narrative;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The duel note's message page: filled when the signer wrote something, left out when not. */
class DuelLetterMessageTest {

    private static final String BODY = "Opening\n%PAGE%\nThey wrote:\n\n%MESSAGE%\n%PAGE%\nStory";

    @Test
    void messageFillsItsPage() {
        assertEquals("Opening\n%PAGE%\nThey wrote:\n\nGive it back.\nNow.\n%PAGE%\nStory",
            DuelLetterFactory.withMessage(BODY, List.of("Give it back.", " ", "Now.")));
    }

    @Test
    void noMessageDropsThePage() {
        assertEquals("Opening\n%PAGE%\nStory", DuelLetterFactory.withMessage(BODY, List.of()));
        assertEquals("Opening\n%PAGE%\nStory", DuelLetterFactory.withMessage(BODY, null));
    }

    @Test
    void signerCannotBreakPages() {
        assertEquals("Opening\n%PAGE%\nThey wrote:\n\nPAGE\n%PAGE%\nStory",
            DuelLetterFactory.withMessage(BODY, List.of("%PAGE%")));
    }

    @Test
    void bodyWithoutTokenIsUnchanged() {
        assertEquals("A\n%PAGE%\nB", DuelLetterFactory.withMessage("A\n%PAGE%\nB", List.of()));
    }
}
