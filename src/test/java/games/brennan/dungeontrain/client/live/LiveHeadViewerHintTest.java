package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.live.LiveHeadViewerHint.State;
import games.brennan.dungeontrain.client.live.LiveHeadViewerHint.Step;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveHeadViewerHintTest {

    private static State bare(State s, int ticks) {
        State now = s;
        for (int i = 0; i < ticks; i++) now = LiveHeadViewerHint.step(now, false, true, false).state();
        return now;
    }

    @Test
    @DisplayName("Putting a TV on (or joining with one on) says it once")
    void onceOnEquip() {
        Step first = LiveHeadViewerHint.step(State.START, true, true, false);
        assertTrue(first.show());
        assertFalse(LiveHeadViewerHint.step(first.state(), true, true, false).show());
    }

    @Test
    @DisplayName("Put on in the inventory: waits for the screen to close, then says it once")
    void waitsForScreen() {
        Step open = LiveHeadViewerHint.step(State.START, true, true, true);
        assertFalse(open.show());
        Step stillOpen = LiveHeadViewerHint.step(open.state(), true, true, true);
        assertFalse(stillOpen.show());
        Step closed = LiveHeadViewerHint.step(stillOpen.state(), true, true, false);
        assertTrue(closed.show());
        assertFalse(LiveHeadViewerHint.step(closed.state(), true, true, false).show());
    }

    @Test
    @DisplayName("Nothing is said while the viewer is on, nor when it is switched off with the TV already on")
    void silentWhenShown() {
        Step on = LiveHeadViewerHint.step(State.START, true, false, false);
        assertFalse(on.show());
        assertFalse(LiveHeadViewerHint.step(on.state(), true, true, false).show());
    }

    @Test
    @DisplayName("Switched on while the line waits behind a screen: nothing to say any more")
    void switchedOnWhileWaiting() {
        Step waiting = LiveHeadViewerHint.step(State.START, true, true, true);
        Step on = LiveHeadViewerHint.step(waiting.state(), true, false, true);
        assertFalse(LiveHeadViewerHint.step(on.state(), true, true, false).show());
    }

    @Test
    @DisplayName("A brief gap on the head (respawn, Live Eye becoming a TV) does not repeat it; a real removal does")
    void gapVersusRemoval() {
        State worn = LiveHeadViewerHint.step(State.START, true, true, false).state();
        assertFalse(LiveHeadViewerHint.step(bare(worn, LiveHeadViewerHint.BARE_TICKS - 1), true, true, false).show());
        assertTrue(LiveHeadViewerHint.step(bare(worn, LiveHeadViewerHint.BARE_TICKS), true, true, false).show());
    }

    @Test
    @DisplayName("Put on and taken off again inside the inventory: never said with a bare head")
    void removedBeforeClosing() {
        State waiting = LiveHeadViewerHint.step(State.START, true, true, true).state();
        assertFalse(LiveHeadViewerHint.step(waiting, false, true, false).show());
    }
}
