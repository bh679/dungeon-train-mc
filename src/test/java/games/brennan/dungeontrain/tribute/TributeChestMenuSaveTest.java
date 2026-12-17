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
        return TributeChestMenu.save(visiting, closing, () -> {
            order.add("player");
            return playerSaves;
        }, () -> order.add("chest"));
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
}
