package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.client.menu.RelayReach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** When Go Online is offered beside New World, and how the two share the row. */
final class GoOnlineButtonTest {

    private static final int GAP = 4;
    private static final int SQUARE = 20 + GAP;
    private static final int ROW = 200;

    @ParameterizedTest
    @EnumSource(RelayReach.State.class)
    void offeredOnlyWhenThePlayersInternetAnswerIsNo(RelayReach.State state) {
        assertEquals(state == RelayReach.State.INTERNET_OFF, GoOnlineButton.offeredFor(state));
    }

    @Test
    void splitsAFreeRowInHalf() {
        assertEquals(98, GoOnlineButton.widthIn(ROW, GAP));
    }

    @Test
    void givesWayToNewWorldAsSquaresTakeTheRow() {
        assertEquals(84, GoOnlineButton.widthIn(ROW - SQUARE, GAP));
        int both = ROW - 2 * SQUARE;
        assertEquals(GoOnlineButton.MIN_W, GoOnlineButton.widthIn(both, GAP));
        assertEquals(GoOnlineButton.NEW_WORLD_MIN_W, both - GAP - GoOnlineButton.widthIn(both, GAP));
    }
}
