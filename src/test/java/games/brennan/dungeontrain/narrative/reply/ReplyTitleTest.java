package games.brennan.dungeontrain.narrative.reply;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplyTitleTest {

    @Test
    void firstReplyHasNoNumber() {
        assertEquals("Re:\"Lost Carriage\"", ReplyTitle.format("Lost Carriage", 1));
    }

    @Test
    void laterRepliesAreNumberedInsideTheQuotes() {
        assertEquals("Re:\"Lost Carriage 2\"", ReplyTitle.format("Lost Carriage", 2));
        assertEquals("Re:\"Lost Carriage 13\"", ReplyTitle.format("Lost Carriage", 13));
    }

    @Test
    void numberBelowOneReadsAsFirst() {
        assertEquals("Re:\"X\"", ReplyTitle.format("X", 0));
    }

    @Test
    void longTitlesAreCutInsideTheQuotesToFitThirtyTwo() {
        String long32 = "The Very Long Tale of the Third Carriage";
        String t1 = ReplyTitle.format(long32, 1);
        String t3 = ReplyTitle.format(long32, 3);
        assertTrue(t1.length() <= 32, t1);
        assertTrue(t3.length() <= 32, t3);
        assertTrue(t3.endsWith("… 3\""), t3);
        assertTrue(t1.startsWith("Re:\"The Very Long"), t1);
    }

    @Test
    void neverSplitsASurrogatePair() {
        String emoji = "a".repeat(24) + "😀" + "tail";
        String t = ReplyTitle.format(emoji, 1);
        assertTrue(t.length() <= 32, t);
        for (int i = 0; i < t.length(); i++) {
            if (Character.isHighSurrogate(t.charAt(i))) {
                assertTrue(i + 1 < t.length() && Character.isLowSurrogate(t.charAt(i + 1)), t);
            }
        }
    }

    @Test
    void blankAndNullRootTitles() {
        assertEquals("Re:\"\"", ReplyTitle.format(null, 1));
        assertEquals("Re:\" 2\"", ReplyTitle.format("  ", 2));
    }
}
