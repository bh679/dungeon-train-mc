package games.brennan.dungeontrain.client.dungeonchest;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestHelpPlacementTest {

    private static final int TITLE_X = 8, WINDOW = 176, BACK_ARROW_X = 98, SIZE = 11;

    @Test
    void sitsJustAfterTheTitle() {
        assertEquals(TITLE_X + 74 + DungeonChestScreen.HELP_GAP, DungeonChestScreen.helpX(TITLE_X, 74, false, WINDOW));
        assertEquals(TITLE_X + 27 + DungeonChestScreen.HELP_GAP, DungeonChestScreen.helpX(TITLE_X, 27, true, WINDOW));
    }

    @Test
    void aLongSetTitleNeverPushesItUnderTheBackArrow() {
        int x = DungeonChestScreen.helpX(TITLE_X, 140, true, WINDOW);
        assertTrue(x + SIZE < BACK_ARROW_X, "ends at " + (x + SIZE));
    }

    @Test
    void aLongChestTitleKeepsItInsideTheWindow() {
        int x = DungeonChestScreen.helpX(TITLE_X, 300, false, WINDOW);
        assertTrue(x + SIZE <= WINDOW - DungeonChestScreen.HELP_EDGE, "ends at " + (x + SIZE));
    }
}
