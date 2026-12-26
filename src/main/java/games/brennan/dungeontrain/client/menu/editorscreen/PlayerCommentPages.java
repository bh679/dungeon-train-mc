package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.builder.relay.ReviewTally;
import games.brennan.dungeontrain.client.menu.MenuRowPainter;
import games.brennan.dungeontrain.client.review.ReviewTallyText;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.List;

/**
 * What other players said about a build, as the last pages of its sheet: a heading, then every comment
 * wrapped to the sheet's width. What does not fit one page goes on to the next, so nothing is ever cut.
 */
final class PlayerCommentPages {

    private static final int TEXT_PAD = 2;
    private static final int TEXT = 0xFFFFFFFF;

    private PlayerCommentPages() {}

    /** The pages for {@code tally} in a sheet {@code body} big. Empty when nobody has said anything. */
    static List<List<FormattedCharSequence>> of(Font font, ReviewTally tally, InventoryEditorLayout.Rect body) {
        List<String> comments = ReviewTallyText.comments(tally);
        if (comments.isEmpty()) return List.of();
        int width = Math.max(1, body.w() - TEXT_PAD * 2);
        List<FormattedCharSequence> lines = new ArrayList<>(font.split(
            Component.literal(EditorScreenLang.text(EditorScreenLang.REVIEW_PLAYERS_SAID))
                .withColor(MenuRowPainter.TEXT_HEADER & 0xFFFFFF), width));
        comments.forEach(comment -> lines.addAll(font.split(Component.literal(comment), width)));
        return paged(lines, body.h() / EditorCreatorPane.LINE_H);
    }

    /** {@code lines} in order, {@code perPage} to a page and at least one. The last page takes what is left. */
    static <T> List<List<T>> paged(List<T> lines, int perPage) {
        int size = Math.max(1, perPage);
        List<List<T>> out = new ArrayList<>();
        for (int from = 0; from < lines.size(); from += size) {
            out.add(List.copyOf(lines.subList(from, Math.min(lines.size(), from + size))));
        }
        return List.copyOf(out);
    }

    static void draw(GuiGraphics g, Font font, InventoryEditorLayout.Rect body, List<FormattedCharSequence> page) {
        int y = body.y();
        for (FormattedCharSequence line : page) {
            g.drawString(font, line, body.x() + TEXT_PAD, y, TEXT, false);
            y += EditorCreatorPane.LINE_H;
        }
    }
}
