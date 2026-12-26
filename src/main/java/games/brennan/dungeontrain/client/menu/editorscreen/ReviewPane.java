package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.menu.MenuRowPainter;
import games.brennan.dungeontrain.client.menu.editorscreen.InventoryEditorLayout.Rect;
import games.brennan.dungeontrain.client.review.ReviewAction;
import games.brennan.dungeontrain.client.review.ReviewClientState;
import games.brennan.dungeontrain.client.review.ReviewControls;
import games.brennan.dungeontrain.client.review.ReviewSprites;
import games.brennan.dungeontrain.client.review.ReviewStatusLines;
import games.brennan.dungeontrain.config.EditorScreenTheme;
import games.brennan.dungeontrain.editor.review.ReviewPhase;
import games.brennan.dungeontrain.editor.review.ReviewRow;
import games.brennan.dungeontrain.editor.review.ReviewStatus;
import games.brennan.dungeontrain.net.ReviewStatePacket;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.util.List;
import java.util.Optional;

/**
 * The X menu during a review: every build waiting, the current one's model, and the same buttons as the
 * panel in the world. Reads the server's snapshot each frame and holds nothing of its own but the scroll.
 */
final class ReviewPane implements EditorPane {

    /** What a click landed on. {@code jumpTo} is a relay id, 0 when it was not a build. */
    record Hit(Optional<ReviewAction> action, int jumpTo) {
        static final Hit NONE = new Hit(Optional.empty(), 0);
    }

    private static final int ICON = 16;
    private static final int LIST_ICON = 10;
    private static final int TEXT_PAD = ReviewPaneLayout.TEXT_PAD;
    private static final int DISABLED_TEXT = 0x60FFFFFF;
    private static final float DISABLED_ALPHA = 0.35F;

    private final ReviewModel model = new ReviewModel();
    private ReviewPaneLayout layout;
    private int scroll;
    private int scrolledFor;

    @Override
    public boolean active() {
        return layout != null;
    }

    void render(GuiGraphics g, Font font, EditorScreenTheme theme, int width, int height, float yaw,
                int mouseX, int mouseY) {
        ReviewStatePacket state = ReviewClientState.snapshot();
        layout = ReviewPaneLayout.of(width, height, state.kid(), state.phase() == ReviewPhase.SEEING_BUILD,
            font.width(EditorScreenLang.text(EditorScreenLang.REVIEW_NEXT)));
        followCurrent(state);
        EditorPanelFrame.draw(g, layout.panel(), theme);
        List.of(layout.list(), layout.preview(), layout.side())
            .forEach(column -> EditorPanelFrame.drawColumn(g, column, theme));
        drawList(g, font, state, mouseX, mouseY);
        ReviewControls.current(state).ifPresent(row -> {
            model.draw(g, font, layout.preview(), row, yaw);
            drawHeading(g, font, row);
        });
        for (ReviewPaneLayout.Button button : layout.buttons()) drawButton(g, font, button, state, mouseX, mouseY);
        drawStatus(g, font, state);
    }

    /** Bring a newly loaded build into sight, once: after that the list stays where it is scrolled to. */
    private void followCurrent(ReviewStatePacket state) {
        int count = state.rows().size();
        scroll = layout.clampScroll(scroll, count);
        if (scrolledFor == state.currentId()) return;
        scrolledFor = state.currentId();
        int index = state.rows().stream().map(ReviewRow::id).toList().indexOf(state.currentId());
        scroll = layout.scrollTo(index, scroll, count);
    }

    private void drawList(GuiGraphics g, Font font, ReviewStatePacket state, int mouseX, int mouseY) {
        List<ReviewRow> rows = state.rows();
        int hovered = layout.rowAt(mouseX, mouseY, scroll, rows.size());
        int end = Math.min(rows.size(), scroll + layout.visibleRows());
        for (int i = scroll; i < end; i++) {
            ReviewRow row = rows.get(i);
            Rect r = layout.rowRect(i - scroll);
            boolean here = row.id() == state.currentId();
            boolean hot = i == hovered && row.testable() && !here;
            g.fill(r.x(), r.y(), r.right(), r.bottom(), !row.testable() ? EditorDetailPane.DISABLED
                : hot ? MenuRowPainter.CELL_HOVER : here ? MenuRowPainter.HIGHLIGHT : MenuRowPainter.CELL_IDLE);
            int textW = r.w() - TEXT_PAD * 2;
            if (row.voted()) {
                textW -= LIST_ICON + TEXT_PAD;
                g.blitSprite(ReviewSprites.of(row.myVote(), true, false), r.right() - LIST_ICON - TEXT_PAD,
                    r.y() + (r.h() - LIST_ICON) / 2, LIST_ICON, LIST_ICON);
            }
            g.drawString(font, fit(font, ReviewControls.nameOf(row), textW), r.x() + TEXT_PAD,
                r.y() + (r.h() - font.lineHeight) / 2 + 1,
                !row.testable() ? DISABLED_TEXT : hot ? MenuRowPainter.TEXT_ON_HOVER : MenuRowPainter.TEXT_NORMAL, false);
        }
    }

    private void drawHeading(GuiGraphics g, Font font, ReviewRow row) {
        Rect side = layout.side();
        int width = side.w() - TEXT_PAD * 2;
        int x = side.x() + TEXT_PAD;
        g.drawString(font, fit(font, ReviewControls.nameOf(row), width), x, side.y() + ReviewPaneLayout.GAP,
            MenuRowPainter.TEXT_HEADER, false);
        if (row.ownerName().isEmpty()) return;
        g.drawString(font, fit(font, EditorScreenLang.text(EditorScreenLang.REVIEW_BY, row.ownerName()), width), x,
            side.y() + ReviewPaneLayout.GAP + ReviewPaneLayout.LINE_H, EditorDetailPane.DIM_TEXT, false);
    }

    private static void drawButton(GuiGraphics g, Font font, ReviewPaneLayout.Button button, ReviewStatePacket state,
                                   int mouseX, int mouseY) {
        ReviewAction action = button.action();
        Rect r = button.rect();
        boolean enabled = ReviewControls.enabled(action, state);
        boolean selected = ReviewControls.selected(action, state);
        boolean hot = enabled && r.contains(mouseX, mouseY);
        g.fill(r.x(), r.y(), r.right(), r.bottom(), !enabled ? EditorDetailPane.DISABLED
            : hot ? MenuRowPainter.CELL_HOVER : selected ? MenuRowPainter.HIGHLIGHT : MenuRowPainter.CELL_IDLE);
        if (action.isVote()) {
            if (!enabled) g.setColor(1.0F, 1.0F, 1.0F, DISABLED_ALPHA);
            g.blitSprite(ReviewSprites.of(action.vote(), selected, hot),
                r.x() + (r.w() - ICON) / 2, r.y() + (r.h() - ICON) / 2, ICON, ICON);
            if (!enabled) g.setColor(1.0F, 1.0F, 1.0F, 1.0F);
            return;
        }
        MenuRowPainter.drawLabel(g, font, fit(font, EditorScreenLang.text(action.labelKey()), r.w() - TEXT_PAD * 2),
            r.x() + r.w() / 2, r.y() + (r.h() - font.lineHeight) / 2 + 1,
            !enabled ? DISABLED_TEXT : hot ? MenuRowPainter.TEXT_ON_HOVER : MenuRowPainter.TEXT_NORMAL, false);
    }

    private void drawStatus(GuiGraphics g, Font font, ReviewStatePacket state) {
        Rect r = layout.status();
        int y = r.y();
        for (String line : ReviewStatusLines.wrapped(state, font, r.w() - TEXT_PAD * 2)) {
            if (y + ReviewPaneLayout.LINE_H > r.bottom()) return;
            g.drawString(font, line, r.x() + TEXT_PAD, y, MenuRowPainter.TEXT_HEADER, false);
            y += ReviewPaneLayout.LINE_H;
        }
    }

    /** {@code text} cut to {@code width} with an ellipsis when it is too long. */
    static String fit(Font font, String text, int width) {
        return font.width(text) <= width ? text : MenuRowPainter.ellipsize(font, text, width);
    }

    /** What pressing the point would do. The build already up and one this world cannot stand do nothing. */
    Hit hitAt(double mouseX, double mouseY) {
        if (layout == null) return Hit.NONE;
        ReviewStatePacket state = ReviewClientState.snapshot();
        int index = layout.rowAt(mouseX, mouseY, scroll, state.rows().size());
        if (index < 0) return new Hit(layout.buttonAt(mouseX, mouseY), 0);
        ReviewRow row = state.rows().get(index);
        return row.testable() && row.id() != state.currentId() ? new Hit(Optional.empty(), row.id()) : Hit.NONE;
    }

    boolean overModel(double mouseX, double mouseY) {
        return layout != null && layout.preview().contains(mouseX, mouseY);
    }

    @Override
    public boolean scrollBy(double mouseX, double mouseY, int dir) {
        if (!layout.list().contains(mouseX, mouseY)) return false;
        scroll = layout.clampScroll(scroll + dir, ReviewClientState.rows().size());
        return true;
    }

    /** A picture's name, and why something greyed out is greyed out. */
    @Override
    public Tooltip tooltipAt(double mouseX, double mouseY) {
        ReviewStatePacket state = ReviewClientState.snapshot();
        int index = layout.rowAt(mouseX, mouseY, scroll, state.rows().size());
        if (index >= 0) {
            return state.rows().get(index).testable() ? Tooltip.NONE
                : Tooltip.of(EditorScreenLang.text(ReviewStatus.CANNOT_TEST));
        }
        return layout.buttonAt(mouseX, mouseY).filter(ReviewAction::isVote)
            .map(action -> Tooltip.of(EditorScreenLang.text(
                action == ReviewAction.SUPER && ReviewControls.superSpent(state)
                    ? ReviewStatus.SUPER_SPENT : action.labelKey())))
            .orElse(Tooltip.NONE);
    }

    void clear() {
        model.clear();
    }
}
