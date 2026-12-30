package games.brennan.dungeontrain.player;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The pure rules behind {@link SharedDeathToll}: where a death's cost is taken in the world it happened in. */
class SharedDeathTollTest {

    @Test
    @DisplayName("the toll follows the lose-everything rule, and never holds in hardcore")
    void appliesWithLoseAll() {
        assertTrue(SharedDeathToll.applies(true, false));
        assertFalse(SharedDeathToll.applies(false, false));
        assertFalse(SharedDeathToll.applies(true, true));
    }

    @Test
    @DisplayName("a host with a guest on, a guest and a dedicated server all pay in the world that stays")
    void takenWhereTheWorldStays() {
        boolean hostWithGuest = SharedRun.endsWorld(true, true, true);
        boolean guest = SharedRun.endsWorld(true, false, true);
        boolean dedicatedAlone = SharedRun.endsWorld(false, false, false);
        assertTrue(SharedDeathToll.takenHere(true, hostWithGuest));
        assertTrue(SharedDeathToll.takenHere(true, guest));
        assertTrue(SharedDeathToll.takenHere(true, dedicatedAlone));
    }

    @Test
    @DisplayName("a host alone pays through the world ending, not here")
    void hostAlonePaysWithTheWorld() {
        assertFalse(SharedDeathToll.takenHere(true, SharedRun.endsWorld(true, true, false)));
    }

    @Test
    @DisplayName("where death takes nothing, nothing is taken here either")
    void nothingWithoutTheRule() {
        assertFalse(SharedDeathToll.takenHere(false, false));
        assertFalse(SharedDeathToll.takenHere(false, true));
    }

    @Test
    @DisplayName("only a drop marked lost counts as one")
    void lostTag() {
        assertTrue(SharedDeathToll.hasLostTag(Set.of(SharedDeathToll.LOST_TAG, "other")));
        assertFalse(SharedDeathToll.hasLostTag(Set.of("dungeontrain_player_drop")));
        assertFalse(SharedDeathToll.hasLostTag(Set.of()));
    }
}
