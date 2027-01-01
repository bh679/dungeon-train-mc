package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.cheat.LiveKickRule.CountLine;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Kick or ban, for each value of the owner's {@code kicksBeforeBan}. */
class LiveKickRuleTest {

    @Test
    @DisplayName("With 3, the first three are kicks and the fourth is a ban")
    void threeKicksThenBan() {
        assertFalse(LiveKickRule.nextIsBan(0, 3));
        assertFalse(LiveKickRule.nextIsBan(2, 3));
        assertTrue(LiveKickRule.nextIsBan(3, 3));
    }

    @Test
    @DisplayName("With 0, the first is a ban")
    void zeroBansAtOnce() {
        assertTrue(LiveKickRule.nextIsBan(0, 0));
    }

    @Test
    @DisplayName("With -1, never a ban")
    void neverBan() {
        assertFalse(LiveKickRule.nextIsBan(500, LiveKickRule.NEVER_BAN));
        assertEquals(CountLine.NO_BANS, LiveKickRule.line(500, LiveKickRule.NEVER_BAN));
    }

    @Test
    @DisplayName("A setting lowered below someone's count bans on the next one")
    void loweredSetting() {
        assertTrue(LiveKickRule.nextIsBan(3, 1));
    }

    @Test
    @DisplayName("The line says kicks are left until the last, then that the next is a ban")
    void lines() {
        assertEquals(CountLine.KICKS_LEFT, LiveKickRule.line(2, 3));
        assertEquals(CountLine.NEXT_IS_BAN, LiveKickRule.line(3, 3));
    }
}
