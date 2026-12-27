package games.brennan.dungeontrain.client.modcheck;

import games.brennan.dungeontrain.client.modcheck.UnsupportedModsScreen.RowState;
import games.brennan.dungeontrain.client.modcheck.UnsupportedModsScreen.UnsupportedMod;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** How a row reads around a re-check of the flagged files. Pure: no screen, no engine. */
class UnsupportedModsScreenRecheckTest {

    private static final UnsupportedMod FILE = new UnsupportedMod("betterend", "BetterEnd", "BetterEnd-21.0.35.jar");
    private static final UnsupportedMod ID = new UnsupportedMod("somemod", "Some Mod");
    private static final Set<String> CHECKED = Set.of("BetterEnd-21.0.35.jar");

    @Test
    @DisplayName("A re-read file's row says checking while the check runs")
    void checking() {
        assertEquals(RowState.CHECKING, UnsupportedModsScreen.rowState(FILE, CHECKED, true, true));
    }

    @Test
    @DisplayName("After the check, the row reads verified only if the file no longer fails")
    void afterCheck() {
        assertEquals(RowState.VERIFIED, UnsupportedModsScreen.rowState(FILE, CHECKED, false, false));
        assertEquals(RowState.NORMAL, UnsupportedModsScreen.rowState(FILE, CHECKED, false, true));
    }

    @Test
    @DisplayName("Rows the check did not read, and unapproved ids, are untouched")
    void untouched() {
        assertEquals(RowState.NORMAL, UnsupportedModsScreen.rowState(FILE, Set.of(), true, false));
        assertEquals(RowState.NORMAL, UnsupportedModsScreen.rowState(ID, CHECKED, true, false));
    }
}
