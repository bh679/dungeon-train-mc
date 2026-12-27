package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.menu.editorscreen.EditorCreatorPane.Slot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which form the creator pane's load slot takes, and which version its button names. */
final class EditorCreatorSlotTest {

    @Test
    @DisplayName("a build that is not here is offered as a Load, whatever versions it has")
    void notHereLoads() {
        assertEquals(Slot.LOAD, EditorCreatorPane.slotFor(false, false, false, false, false, true));
        assertEquals(Slot.LOAD, EditorCreatorPane.slotFor(false, true, false, false, false, true));
    }

    @Test
    @DisplayName("a build that is here reloads where it has versions, and only says so where it has none")
    void hereReloads() {
        assertEquals(Slot.RELOAD, EditorCreatorPane.slotFor(true, false, false, false, false, true));
        assertEquals(Slot.LOADED, EditorCreatorPane.slotFor(true, false, false, false, false, false));
    }

    @Test
    @DisplayName("Shift, and a copy whose name was taken, still offer the copy")
    void copyWins() {
        assertEquals(Slot.LOAD, EditorCreatorPane.slotFor(true, false, false, false, true, true));
        assertEquals(Slot.LOAD, EditorCreatorPane.slotFor(true, false, false, true, false, true));
    }

    @Test
    @DisplayName("a reload in flight holds the slot; a load in flight keeps the Load row")
    void inFlight() {
        assertEquals(Slot.RELOADING, EditorCreatorPane.slotFor(true, true, true, false, false, true));
        assertEquals(Slot.LOAD, EditorCreatorPane.slotFor(true, true, false, false, false, true));
    }

    @Test
    @DisplayName("the button counts versions as the strip does, and Current has no number")
    void numbersMatchTheStrip() {
        int[] seqs = {1, 4, 9};
        assertEquals(1, VersionStrip.numberOf(seqs, 1));
        assertEquals(3, VersionStrip.numberOf(seqs, 9));
        assertEquals(0, VersionStrip.numberOf(seqs, 0));
        assertEquals(0, VersionStrip.numberOf(seqs, 7), "a version that is not listed is the current build");
        assertEquals(0, VersionStrip.numberOf(null, 4));
    }

    @Test
    @DisplayName("a build filed as a whole room is remembered, and forgotten when loaded another way")
    void wholeRooms() {
        assertFalse(EditorCreatorBuilds.landedWhole(991));
        EditorCreatorBuilds.landedAsWhole(991, true);
        assertTrue(EditorCreatorBuilds.landedWhole(991));
        EditorCreatorBuilds.landedAsWhole(991, false);
        assertFalse(EditorCreatorBuilds.landedWhole(991));
    }
}
