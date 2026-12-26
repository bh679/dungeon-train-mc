package games.brennan.dungeontrain.client.review;

import games.brennan.dungeontrain.client.menu.editorscreen.EditorScreenLang;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;

/** What a review says under its buttons: Loading while a build is on its way, then the server's word. */
public final class ReviewStatusLines {

    private ReviewStatusLines() {}

    /** The messages, one string each, none of them wrapped. */
    public static List<String> messages(ReviewStatePacket state) {
        List<String> out = new ArrayList<>();
        if (state.phase() == ReviewPhase.LOADING) out.add(EditorScreenLang.text(EditorScreenLang.REVIEW_LOADING));
        if (!state.statusKey().isEmpty()) out.add(EditorScreenLang.text(state.statusKey()));
        return List.copyOf(out);
    }

    /** The messages broken into lines no wider than {@code width} font pixels. */
    public static List<String> wrapped(ReviewStatePacket state, Font font, int width) {
        return messages(state).stream()
            .flatMap(message -> font.getSplitter().splitLines(message, width, Style.EMPTY).stream())
            .map(FormattedText::getString)
            .toList();
    }
}
