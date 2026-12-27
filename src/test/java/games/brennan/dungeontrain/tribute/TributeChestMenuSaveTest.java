package games.brennan.dungeontrain.tribute;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which of the Tribute Chest and the player is written first. */
final class TributeChestMenuSaveTest {

    private final List<String> order = new ArrayList<>();

    private boolean save(boolean visiting, boolean closing, boolean playerSaves) {
        return save(visiting, closing, playerSaves, true);
    }

    private boolean save(boolean visiting, boolean closing, boolean playerSaves, boolean chestSaves) {
        return TributeChestMenu.save(visiting, closing, () -> {
            order.add("player");
            return playerSaves;
        }, () -> {
            order.add("chest");
            return chestSaves;
        });
    }

    @Test
    @DisplayName("the chest could not be written: it does not count as stored")
    void chestWriteFails() {
        assertFalse(save(false, false, true, false));
        assertEquals(List.of("player", "chest"), order);
    }

    @Test
    @DisplayName("the chest could not be written as the menu closes: still not stored")
    void chestWriteFailsClosing() {
        assertFalse(save(false, true, true, false));
        assertFalse(save(false, true, false, false));
    }

    @Test
    @DisplayName("on a death visit the chest could not be written: not stored, and the player's record waits")
    void chestWriteFailsVisiting() {
        assertFalse(save(true, false, true, false));
        assertEquals(List.of("chest"), order);
    }

    @Test
    @DisplayName("alive: the player first, then the chest")
    void alive() {
        assertTrue(save(false, false, true));
        assertEquals(List.of("player", "chest"), order);
    }

    @Test
    @DisplayName("on a death visit: the chest first, then the player and the visit's record")
    void visiting() {
        assertTrue(save(true, false, true));
        assertEquals(List.of("chest", "player"), order);
    }

    @Test
    @DisplayName("the player could not be saved: the chest waits for the next click")
    void waits() {
        assertFalse(save(false, false, false));
        assertEquals(List.of("player"), order);
    }

    @Test
    @DisplayName("the player could not be saved and the menu closes: the chest keeps the items")
    void closing() {
        assertTrue(save(false, true, false));
        assertEquals(List.of("player", "chest"), order);
    }

    private boolean saveRun(boolean took, boolean closing, boolean removalsSave, boolean playerSaves) {
        return TributeChestMenu.saveRun(took, closing, () -> {
            order.add("removals");
            return removalsSave;
        }, () -> {
            order.add("player");
            return playerSaves;
        }, () -> order.add("chest"));
    }

    @Test
    @DisplayName("a run, something put in: the player first, then the chest")
    void runPut() {
        assertTrue(saveRun(false, false, true, true));
        assertEquals(List.of("player", "chest"), order);
    }

    @Test
    @DisplayName("a run, something taken: it leaves the chest before the player is saved with it")
    void runTook() {
        assertTrue(saveRun(true, false, true, true));
        assertEquals(List.of("removals", "player", "chest"), order);
    }

    @Test
    @DisplayName("a run, the chest could not be written: the player is not saved holding what is still in it")
    void runRemovalsFail() {
        assertFalse(saveRun(true, false, false, true));
        assertEquals(List.of("removals"), order);
    }

    @Test
    @DisplayName("a run, the player could not be saved: the chest waits, or is stored as the menu closes")
    void runPlayerFails() {
        assertFalse(saveRun(false, false, true, false));
        assertEquals(List.of("player"), order);
        order.clear();
        assertTrue(saveRun(false, true, true, false));
        assertEquals(List.of("player", "chest"), order);
    }

    @Test
    @DisplayName("closed unwritten: the chest is kept for later, and nothing is handed back")
    void closedUnwrittenIsKept() {
        assertTrue(TributeChestMenu.closeUnstored(() -> true, () -> order.add("handed back")));
        assertTrue(order.isEmpty());
    }

    @Test
    @DisplayName("closed unwritten and it could not be kept either: what went in is handed back")
    void closedUnwrittenAndNotKept() {
        assertFalse(TributeChestMenu.closeUnstored(() -> false, () -> order.add("handed back")));
        assertEquals(List.of("handed back"), order);
    }
}
