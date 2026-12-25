package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.event.MultiplayerAfk.Rule;
import games.brennan.dungeontrain.event.MultiplayerAfk.Step;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.event.MultiplayerAfk.ACT_TICKS;
import static games.brennan.dungeontrain.event.MultiplayerAfk.WARN_TICKS;
import static games.brennan.dungeontrain.event.MultiplayerAfk.exempt;
import static games.brennan.dungeontrain.event.MultiplayerAfk.idleTicks;
import static games.brennan.dungeontrain.event.MultiplayerAfk.rule;
import static games.brennan.dungeontrain.event.MultiplayerAfk.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MultiplayerAfkTest {

    @Test
    @DisplayName("who is idle decides what happens to them")
    void rules() {
        assertEquals(Rule.DISCONNECT, rule(true, false, false, 1), "alone on a dedicated server");
        assertEquals(Rule.DISCONNECT, rule(true, false, false, 8), "a dedicated server with others on");
        assertEquals(Rule.DISCONNECT, rule(false, false, true, 2), "a guest on a LAN world");
        assertEquals(Rule.NONE, rule(false, true, false, 1), "singleplayer, not shared: the pause owns it");
        assertEquals(Rule.BED_SAVE, rule(false, true, true, 1), "the host alone on a shared world");
        assertEquals(Rule.WORLD_PAUSE, rule(false, true, true, 2), "the host with a guest on");
    }

    @Test
    @DisplayName("warned once at 4 minutes, taken out at 5")
    void steps() {
        assertEquals(20L * 240L, WARN_TICKS);
        assertEquals(20L * 300L, ACT_TICKS);
        long lead = MultiplayerAfk.WARNING_LEAD_TICKS;
        assertEquals(20L * 60L, lead);
        assertEquals(Step.NONE, step(WARN_TICKS - 1, -1));
        assertEquals(Step.WARN, step(WARN_TICKS, -1));
        assertEquals(Step.NONE, step(WARN_TICKS + 200, 200), "only one warning per idle spell");
        assertEquals(Step.NONE, step(ACT_TICKS - 1, lead - 1));
        assertEquals(Step.ACT, step(ACT_TICKS, lead));
        assertEquals(Step.WARN, step(ACT_TICKS + 5000, -1), "long idle but never warned: the warning comes first");
        assertEquals(Step.NONE, step(ACT_TICKS + 5000, lead - 1), "and the whole minute follows it");
        assertEquals(Step.ACT, step(ACT_TICKS + 5000, lead));
        assertEquals(Step.NONE, step(-1, -1), "a player the tracker has not seen is never idle");
    }

    @Test
    @DisplayName("idle time is measured from the last sign of presence")
    void idle() {
        assertEquals(-1L, idleTicks(5000L, -1L), "never seen");
        assertEquals(4800L, idleTicks(5000L, 200L));
        assertEquals(0L, idleTicks(100L, 200L), "a stamp ahead of the clock is not idle time");
    }

    @Test
    @DisplayName("the same people the singleplayer pause leaves alone")
    void exemptions() {
        assertFalse(exempt(true, false, false, true, false), "a living ranked player in a run");
        assertTrue(exempt(false, false, false, true, false), "dead");
        assertTrue(exempt(true, true, false, true, false), "spectator");
        assertTrue(exempt(true, false, true, true, false), "Free Play");
        assertTrue(exempt(true, false, false, false, false), "an editor or Train Builder world");
        assertTrue(exempt(true, false, false, true, true), "visiting a tribute room");
    }

    @Test
    @DisplayName("each rule warns of what it is about to do")
    void warningLines() {
        assertEquals("chat.dungeontrain.afk.warning", MultiplayerAfk.warningKey(MultiplayerAfk.Rule.DISCONNECT));
        assertEquals("chat.dungeontrain.afk.warning.host", MultiplayerAfk.warningKey(MultiplayerAfk.Rule.BED_SAVE));
        assertEquals("chat.dungeontrain.afk.warning.host_guests",
            MultiplayerAfk.warningKey(MultiplayerAfk.Rule.WORLD_PAUSE));
    }

    @Test
    @DisplayName("a warning given under another rule does not count: told again, a new minute")
    void warningIsPerRule() {
        MultiplayerAfk.Warned pause = new MultiplayerAfk.Warned(MultiplayerAfk.Rule.WORLD_PAUSE, 1000);
        assertEquals(-1L, MultiplayerAfk.ticksSinceWarned(null, MultiplayerAfk.Rule.WORLD_PAUSE, 1500));
        assertEquals(500L, MultiplayerAfk.ticksSinceWarned(pause, MultiplayerAfk.Rule.WORLD_PAUSE, 1500));
        assertEquals(-1L, MultiplayerAfk.ticksSinceWarned(pause, MultiplayerAfk.Rule.BED_SAVE, 9000),
            "the last guest left: the lone-host warning comes first");
        assertEquals(Step.WARN, step(ACT_TICKS + 9000,
            MultiplayerAfk.ticksSinceWarned(pause, MultiplayerAfk.Rule.BED_SAVE, 9000)));
    }
}
