package games.brennan.dungeontrain.client.consign;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.util.FormattedCharSequence;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A seller's barter book on paper: the text wrapped to the box, as many lines a page as fit, with
 * arrows to turn pages and a flag to report it. Seller text is drawn as plain text, never as formatting.
 */
final class BookView {

    private static final String KEY = ConsignmentScreen.KEY;
    private int page;
    private boolean reported;

    void reset() {
        page = 0;
        reported = false;
    }

    static final int MAX_LINES = 3;
    private static final int LINE_H = 9;
    /** Room on the right of the text for the one column holding the flag and the page arrows. */
    private static final int SIDE = 14;

    /** How tall the note is for {@code text}: one row per line, up to {@link #MAX_LINES} (then it pages). */
    static int heightFor(Font font, String text, int w) {
        int lines = Math.max(1, Math.min(MAX_LINES, wrap(font, text, w).size()));
        return lines * LINE_H + 5;
    }

    /** The last note wrapped, kept so a long one isn't wrapped again every frame. */
    @Nullable private static String wrappedText;
    private static int wrappedWidth = -1;
    @Nullable private static Font wrappedFont;
    private static List<FormattedCharSequence> wrapped = List.of();

    /** {@code text} wrapped to the box {@code w} wide, as plain text (formatting codes were stripped at parse). */
    private static List<FormattedCharSequence> wrap(Font font, String text, int w) {
        if (font != wrappedFont || w != wrappedWidth || !text.equals(wrappedText)) {
            wrapped = font.split(FormattedText.of(text), w - SIDE - 4);
            wrappedText = text;
            wrappedWidth = w;
            wrappedFont = font;
        }
        return wrapped;
    }

    /**
     * The seller's note on paper, sized to its text: a short note is one row with the report flag on
     * it; a longer one grows to {@link #MAX_LINES} rows and pages past that.
     */
    void draw(GuiGraphics g, Font font, ConsignUi ui, String text, int x, int y, int w, @Nullable Runnable onReport) {
        int h = heightFor(font, text, w);
        g.fill(x, y, x + w, y + h, ConsignUi.BOOK_EDGE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, ConsignUi.BOOK_FACE);
        List<FormattedCharSequence> lines = wrap(font, text, w);
        int pages = Math.max(1, (lines.size() + MAX_LINES - 1) / MAX_LINES);
        page = Math.min(page, pages - 1);
        for (int i = 0; i < MAX_LINES && page * MAX_LINES + i < lines.size(); i++) {
            g.drawString(font, lines.get(page * MAX_LINES + i), x + 3, y + 3 + i * LINE_H, ConsignUi.TEXT_BOOK, false);
        }
        int ax = x + w - 11;
        if (pages > 1) {
            // A paged note is always MAX_LINES tall: the arrows take the top two rows of the right-hand
            // column and the flag the bottom one, so none of them sit over the text.
            if (page > 0) {
                g.drawString(font, "▲", ax, y + 2, ConsignUi.BOOK_EDGE, false);
                ui.hot(ax - 1, y + 1, 9, 9, () -> page--, List.of(Component.translatable(KEY + "book.previous")));
            }
            if (page < pages - 1) {
                g.drawString(font, "▼", ax, y + 2 + LINE_H, ConsignUi.BOOK_EDGE, false);
                ui.hot(ax - 1, y + 1 + LINE_H, 9, 9, () -> page++, List.of(Component.translatable(KEY + "book.next")));
            }
        }
        if (onReport != null && !reported) {
            g.drawString(font, "⚑", ax, y + h - 10, 0xFF9A3030, false);
            ui.hot(ax - 1, y + h - 11, 9, 10, () -> {
                reported = true;
                onReport.run();
            }, List.of(Component.translatable(KEY + "book.report")));
        }
    }
}
