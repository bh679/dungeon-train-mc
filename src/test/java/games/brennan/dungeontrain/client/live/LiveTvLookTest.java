package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.client.live.LiveTvLook.Look;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LiveTvLookTest {

    private static final Look TV_A = new Look(new BlockPos(1, 2, 3), 1);
    private static final Look TV_B = new Look(new BlockPos(9, 2, 3), 2);

    @AfterEach
    void forget() {
        LiveTvLook.reset();
    }

    @Test
    @DisplayName("hold: looking away leaves at once, unless the chat box is open")
    void hold() {
        assertEquals(TV_A, LiveTvLook.hold(TV_A, null, false), "crosshair on a TV");
        assertNull(LiveTvLook.hold(null, TV_A, false), "looked away: out at once");
        assertEquals(TV_A, LiveTvLook.hold(null, TV_A, true), "looked away mid-line: still in");
        assertNull(LiveTvLook.hold(null, null, true), "the chat box alone is no look");
        assertEquals(TV_B, LiveTvLook.hold(TV_B, TV_A, true), "another TV takes over");
    }

    @Test
    @DisplayName("tipDue: once per TV, and never once a TV has been worn")
    void tipDue() {
        assertTrue(LiveTvLook.tipDue(false, false));
        assertFalse(LiveTvLook.tipDue(false, true), "this TV already tipped");
        assertFalse(LiveTvLook.tipDue(true, false), "has worn a TV");
    }

    @Test
    @DisplayName("claimTip: each TV tips once a session; a worn TV ends it")
    void claimTip() {
        assertTrue(LiveTvLook.claimTip(TV_A, false));
        assertFalse(LiveTvLook.claimTip(TV_A, false), "same TV again");
        assertTrue(LiveTvLook.claimTip(TV_B, false), "another TV");
        LiveTvLook.reset();
        assertFalse(LiveTvLook.claimTip(TV_A, true), "worn a TV since");
        assertTrue(LiveTvLook.claimTip(TV_A, false), "a new session, never worn one");
    }
}
