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

    void draw(GuiGraphics g, Font font, ConsignUi ui, String text, int x, int y, int w, int h,
              @Nullable Runnable onReport) {
        g.fill(x, y, x + w, y + h, ConsignUi.BOOK_EDGE);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, ConsignUi.BOOK_FACE);
        List<FormattedCharSequence> lines = font.split(FormattedText.of(text), w - 18);
        int perPage = Math.max(1, (h - 4) / 9);
        int pages = Math.max(1, (lines.size() + perPage - 1) / perPage);
        page = Math.min(page, pages - 1);
        for (int i = 0; i < perPage && page * perPage + i < lines.size(); i++) {
            g.drawString(font, lines.get(page * perPage + i), x + 3, y + 3 + i * 9, ConsignUi.TEXT_BOOK, false);
        }
        int ax = x + w - 12;
        if (page > 0) {
            g.drawString(font, "▲", ax, y + 2, ConsignUi.BOOK_EDGE, false);
            ui.hot(ax - 1, y + 1, 9, 9, () -> page--, List.of(Component.translatable(KEY + "book.previous")));
        }
        if (page < pages - 1) {
            g.drawString(font, "▼", ax, y + h / 2 - 4, ConsignUi.BOOK_EDGE, false);
            ui.hot(ax - 1, y + h / 2 - 5, 9, 9, () -> page++, List.of(Component.translatable(KEY + "book.next")));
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
