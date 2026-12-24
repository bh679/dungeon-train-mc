package games.brennan.dungeontrain.tribute.stash;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which of the two chests on the stash screen reaches disk first. */
final class TributeStashOrderTest {

    private final List<String> order = new ArrayList<>();

    private boolean store(boolean visiting, boolean removalsSave, boolean tributeSaves) {
        return TributeStashMenu.givingFirst(visiting, () -> {
            order.add("dungeon removals");
            return removalsSave;
        }, () -> {
            order.add("tribute");
            return tributeSaves;
        });
    }

    @Test
    @DisplayName("what left the Dungeon Chest leaves its file before the Tribute Chest is written")
    void givingFirst() {
        assertTrue(store(false, true, true));
        assertEquals(List.of("dungeon removals", "tribute"), order);
    }

    @Test
    @DisplayName("the Dungeon Chest's file still holds what left it: the Tribute Chest waits")
    void waits() {
        assertFalse(store(false, false, true));
        assertEquals(List.of("dungeon removals"), order);
    }

    @Test
    @DisplayName("on a visit its record goes first instead, so only the Tribute Chest is written here")
    void visiting() {
        assertTrue(store(true, true, true));
        assertEquals(List.of("tribute"), order);
    }

    @Test
    @DisplayName("the Tribute Chest could not be written: not stored")
    void tributeFails() {
        assertFalse(store(false, true, false));
    }
}
