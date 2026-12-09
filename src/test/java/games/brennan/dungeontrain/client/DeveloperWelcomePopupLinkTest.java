package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.credits.CommunityLinkClient;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A linked Discord skips the welcome popup; anything short of a good "linked" answer still shows it. */
class DeveloperWelcomePopupLinkTest {

    private static CommunityLinkClient.Status status(boolean ok, boolean linked) {
        return new CommunityLinkClient.Status(ok, linked, true, Map.of(), "", CommunityLinkClient.Error.NONE);
    }

    @Test
    void linkedSkipsPopup() {
        assertTrue(DeveloperWelcomePopupHandler.isDiscordLinked(status(true, true)));
    }

    @Test
    void notLinkedShowsPopup() {
        assertFalse(DeveloperWelcomePopupHandler.isDiscordLinked(status(true, false)));
    }

    @Test
    void noAnswerShowsPopup() {
        assertFalse(DeveloperWelcomePopupHandler.isDiscordLinked(null));
    }

    @Test
    void failedAnswerShowsPopup() {
        assertFalse(DeveloperWelcomePopupHandler.isDiscordLinked(status(false, true)));
    }
}
