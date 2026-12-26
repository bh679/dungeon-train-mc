package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.builder.LivePlotPreview;
import games.brennan.dungeontrain.client.builder.WorkbenchPreviews;
import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.client.review.ReviewControls;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewShelf;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

/**
 * The turning model of the build being reviewed.
 *
 * <p>The build is on the server's own shelf while it is reviewed, so a player hosting the world bakes it
 * straight from there. A player on somebody else's server asks for it with the request the editor already
 * has for a plot's model; the server answers a reviewer with the build. Neither needs to know who made it,
 * which a reviewer is never told. Until there is a model, its name stands in.</p>
 */
final class ReviewModel {

    private static final String KEY_PREFIX = "review:";
    private static final int CAPTION_PAD = 3;

    /** The build last asked of the server, so each is asked for once. */
    private int askedFor;

    void draw(GuiGraphics g, Font font, InventoryEditorLayout.Rect r, ReviewRow row, float yaw) {
        g.fill(r.x(), r.y(), r.right(), r.bottom(), PreviewPane.BACKDROP);
        if (!drawModel(g, r, row, yaw)) {
            String text = EditorScreenLang.text(ReviewClientState.phase() == ReviewPhase.LOADING
                ? EditorScreenLang.REVIEW_LOADING : EditorScreenLang.REVIEW_NO_MODEL);
            centred(g, font, r, ReviewControls.nameOf(row), r.y() + r.h() / 2 - font.lineHeight - 1, PreviewPane.CAPTION);
            centred(g, font, r, text, r.y() + r.h() / 2 + 1, PreviewPane.HINT);
        }
        centred(g, font, r, caption(row), r.bottom() - font.lineHeight - CAPTION_PAD, PreviewPane.CAPTION);
    }

    /** What it is and how big: the one line about a build that does not need its blocks. */
    static String caption(ReviewRow row) {
        String kind = EditorScreenLang.text(EditorCreatorBuilds.kindKey(row.kind()));
        return row.l() > 0 && row.h() > 0 && row.w() > 0
            ? kind + "  " + EditorCreatorPane.dims(row.l(), row.h(), row.w()) : kind;
    }

    private boolean drawModel(GuiGraphics g, InventoryEditorLayout.Rect r, ReviewRow row, float yaw) {
        // Only the host's disk holds this review's shelf: another client's could hold a leftover of its own.
        if (Minecraft.getInstance().hasSingleplayerServer()) {
            return WorkbenchPreviews.draw(g, ReviewShelf.idFor(row.id()), r.x(), r.y(), r.w(), r.h(), yaw, PreviewPane.FILL);
        }
        String key = KEY_PREFIX + row.id();
        ReviewPhase phase = ReviewClientState.phase();
        if (askedFor != row.id() && (phase == ReviewPhase.TESTING || phase == ReviewPhase.SEEING_BUILD)) {
            askedFor = row.id();
            LivePlotPreview.request(key);
        }
        return LivePlotPreview.draw(g, key, r.x(), r.y(), r.w(), r.h(), yaw, PreviewPane.FILL);
    }

    private static void centred(GuiGraphics g, Font font, InventoryEditorLayout.Rect r, String text, int y, int colour) {
        String shown = ReviewPane.fit(font, text, r.w() - CAPTION_PAD * 2);
        g.drawString(font, shown, r.x() + (r.w() - font.width(shown)) / 2, y, colour, true);
    }

    /** Let go of the baked models, on the way out of the screen. */
    void clear() {
        WorkbenchPreviews.clear();
        LivePlotPreview.clear();
        askedFor = 0;
    }
}
