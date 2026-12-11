package games.brennan.dungeontrain.client.widget;

import net.minecraft.client.StringSplitter;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;

/**
 * Word wrap for {@link ExpandingEditBox}: the value split into display lines by index, the way vanilla's
 * {@code MultilineTextField} reflows, so a caret position maps to a line and column. Pure (takes the
 * splitter), so it is unit-testable without a font.
 */
public final class TextWrap {

    /** One display line: {@code value.substring(begin, end)}. A wrap's breaking space belongs to no line. */
    public record Span(int begin, int end) {}

    private TextWrap() {}

    /** The display lines of {@code value} at {@code width} pixels. Never empty: "" is one empty line. */
    public static List<Span> lines(StringSplitter splitter, String value, int width) {
        List<Span> out = new ArrayList<>();
        if (value != null && !value.isEmpty() && width > 0) {
            splitter.splitLines(value, width, Style.EMPTY, false, (style, begin, end) -> out.add(new Span(begin, end)));
        }
        if (out.isEmpty()) out.add(new Span(0, 0));
        return List.copyOf(out);
    }

    /** The line the caret at {@code pos} sits on: the first line whose span holds it, else the last. */
    public static int lineOf(List<Span> lines, int pos) {
        for (int i = 0; i < lines.size(); i++) {
            Span s = lines.get(i);
            if (pos >= s.begin() && pos <= s.end()) return i;
        }
        return lines.isEmpty() ? 0 : lines.size() - 1;
    }

    /** The first line to draw so {@code caretLine} shows in a window of {@code visible} lines starting near {@code scroll}. */
    public static int scrollFor(int scroll, int caretLine, int visible, int lineCount) {
        int v = Math.max(1, visible);
        int s = scroll;
        if (caretLine < s) s = caretLine;
        if (caretLine >= s + v) s = caretLine - v + 1;
        return Math.max(0, Math.min(s, Math.max(0, lineCount - v)));
    }
}
