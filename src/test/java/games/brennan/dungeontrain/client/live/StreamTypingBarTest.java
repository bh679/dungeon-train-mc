package games.brennan.dungeontrain.client.live;

import games.brennan.dungeontrain.config.LiveFeedClientConfig.NameTag;
import org.junit.jupiter.api.Test;

import static games.brennan.dungeontrain.client.live.StreamTypingBar.DOT_MIN;
import static games.brennan.dungeontrain.client.live.StreamTypingBar.DOT_PERIOD_MS;
import static games.brennan.dungeontrain.client.live.StreamTypingBar.DOT_STAGGER_MS;
import static games.brennan.dungeontrain.client.live.StreamTypingBar.dotAlpha;
import static games.brennan.dungeontrain.client.live.StreamTypingBar.key;
import static games.brennan.dungeontrain.client.live.StreamTypingBar.name;
import static games.brennan.dungeontrain.client.live.StreamTypingBar.shown;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Viewers are told the streamer is typing, by the name the streamer chose and no other. */
class StreamTypingBarTest {

    @Test
    void showsWhileAnyTextBoxIsOpen() {
        assertTrue(shown(true, false, false), "chat box");
        assertTrue(shown(false, true, false), "sign");
        assertTrue(shown(false, false, true), "a text box in a menu");
        assertFalse(shown(false, false, false), "a menu with nothing being typed");
        assertFalse(shown(null), "no screen open");
    }

    @Test
    void theNameIsTheOneOnThePill() {
        assertEquals("Steve", name(NameTag.MINECRAFT, false, "Steve", true, "brennan"));
        assertEquals("brennan", name(NameTag.DISCORD, false, "Steve", true, "brennan"));
    }

    @Test
    void noNameWhenTheStreamerShowsNone() {
        assertEquals("", name(NameTag.NONE, false, "Steve", true, "brennan"));
        assertEquals("", name(NameTag.DISCORD, false, "Steve", false, null), "Discord unlinked: never the Minecraft name");
    }

    @Test
    void kidModeNeverShowsAName() {
        for (NameTag tag : NameTag.values()) assertEquals("", name(tag, true, "Steve", true, "brennan"));
    }

    @Test
    void anUnnamedStripHasItsOwnText() {
        assertEquals(StreamTypingBar.UNNAMED_KEY, key(""));
        assertEquals(StreamTypingBar.LABEL_KEY, key("Steve"));
    }

    @Test
    void theDotsLightInTurn() {
        long peak = DOT_PERIOD_MS / 4;
        for (int i = 0; i < StreamTypingBar.DOTS; i++) {
            assertEquals(1.0, dotAlpha(i, peak + i * DOT_STAGGER_MS), 1e-9, "dot " + i + " at its own peak");
        }
        assertTrue(dotAlpha(0, peak) > dotAlpha(1, peak));
        assertTrue(dotAlpha(1, peak) > dotAlpha(2, peak));
    }

    @Test
    void aDotNeverGoesOutAndTheRoundRepeats() {
        for (long t = -DOT_PERIOD_MS; t < 2 * DOT_PERIOD_MS; t += 37) {
            for (int i = 0; i < StreamTypingBar.DOTS; i++) {
                double a = dotAlpha(i, t);
                assertTrue(a >= DOT_MIN - 1e-9 && a <= 1 + 1e-9, "alpha in range at " + t);
                assertEquals(a, dotAlpha(i, t + DOT_PERIOD_MS), 1e-9);
            }
        }
    }

    @Test
    void theStripSitsClearOfTheHotbarAndUnderTheChatLines() {
        int guiH = 360;
        int top = StreamTypingBar.top(guiH);
        int bottom = top + StreamTypingBar.height();
        assertTrue(bottom <= guiH - 22, "above the hotbar row");
        assertTrue(top >= guiH - 40, "below where chat lines end");
    }
}
