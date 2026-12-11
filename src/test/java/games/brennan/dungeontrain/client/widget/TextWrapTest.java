package games.brennan.dungeontrain.client.widget;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import net.minecraft.client.StringSplitter;
import org.junit.jupiter.api.Test;

/** The growing bug-report field's wrap, caret line, scroll and height math ({@link TextWrap}, {@link ExpandingEditBox}). */
class TextWrapTest {

    /** Every character 6 px wide. */
    private static final StringSplitter SPLITTER = new StringSplitter((cp, style) -> 6f);

    @Test
    void emptyIsOneEmptyLine() {
        assertEquals(List.of(new TextWrap.Span(0, 0)), TextWrap.lines(SPLITTER, "", 100));
    }

    @Test
    void shortTextStaysOnOneLine() {
        assertEquals(1, TextWrap.lines(SPLITTER, "hello", 100).size());
    }

    @Test
    void wrapsAtWordsAndCoversTheText() {
        String v = "the train stopped and every carriage went invisible";
        List<TextWrap.Span> lines = TextWrap.lines(SPLITTER, v, 60); // 10 chars a line
        assertEquals(true, lines.size() > 1);
        StringBuilder joined = new StringBuilder();
        for (TextWrap.Span s : lines) {
            String part = v.substring(s.begin(), s.end());
            assertEquals(true, part.length() <= 10, part);
            if (joined.length() > 0) joined.append(' ');
            joined.append(part.strip());
        }
        assertEquals(v, joined.toString());
    }

    @Test
    void caretLineFollowsPosition() {
        List<TextWrap.Span> lines = List.of(new TextWrap.Span(0, 5), new TextWrap.Span(6, 11));
        assertEquals(0, TextWrap.lineOf(lines, 0));
        assertEquals(0, TextWrap.lineOf(lines, 5));
        assertEquals(1, TextWrap.lineOf(lines, 6));
        assertEquals(1, TextWrap.lineOf(lines, 11));
        assertEquals(1, TextWrap.lineOf(lines, 99));
    }

    @Test
    void scrollKeepsCaretInView() {
        assertEquals(0, TextWrap.scrollFor(0, 2, 3, 8));
        assertEquals(1, TextWrap.scrollFor(0, 3, 3, 8));
        assertEquals(2, TextWrap.scrollFor(4, 2, 3, 8));
        assertEquals(5, TextWrap.scrollFor(9, 7, 3, 8));
        assertEquals(0, TextWrap.scrollFor(3, 0, 5, 2));
    }

    @Test
    void expandsOnceTheTextOverflowsTheOneLineField() {
        assertEquals(false, ExpandingEditBox.overflows(92, 100));
        assertEquals(true, ExpandingEditBox.overflows(93, 100));
        assertEquals(false, ExpandingEditBox.overflows(0, 100));
    }

    @Test
    void expandedBoxTakesAllTheRoomItIsGiven() {
        assertEquals(16, ExpandingEditBox.heightFor(false, 16, 200));
        assertEquals(200, ExpandingEditBox.heightFor(true, 16, 200));
        assertEquals(16, ExpandingEditBox.heightFor(true, 16, 4));
    }
}
