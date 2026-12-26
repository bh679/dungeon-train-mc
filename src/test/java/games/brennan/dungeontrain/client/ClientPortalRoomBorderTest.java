package games.brennan.dungeontrain.client;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How long the border stays red after building past the edge of a tribute room. */
class ClientPortalRoomBorderTest {

    @AfterEach
    void forget() {
        ClientPortalRoomBorder.reset();
    }

    @Test
    void redForThreeSecondsFromTheLastBlock() {
        assertFalse(ClientPortalRoomBorder.alerting(1_000L), "nothing placed yet");
        ClientPortalRoomBorder.alert(1_000L);
        assertTrue(ClientPortalRoomBorder.alerting(1_000L));
        assertTrue(ClientPortalRoomBorder.alerting(3_999L));
        assertFalse(ClientPortalRoomBorder.alerting(4_000L));
        ClientPortalRoomBorder.alert(3_000L);
        assertTrue(ClientPortalRoomBorder.alerting(5_999L), "another block starts the time again");
    }

    @Test
    void neverFollowsAPlayerIntoTheNextWorld() {
        ClientPortalRoomBorder.alert(1_000L);
        ClientPortalRoomBorder.reset();
        assertFalse(ClientPortalRoomBorder.alerting(1_001L));
    }
}
