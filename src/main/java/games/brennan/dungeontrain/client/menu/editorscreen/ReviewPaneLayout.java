package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.menu.editorscreen.InventoryEditorLayout.Rect;
import games.brennan.dungeontrain.client.review.ReviewAction;
import games.brennan.dungeontrain.client.review.ReviewControls;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Where the X menu's review view puts things: the builds down the left, the current one's model in the
 * middle, and its name and buttons on the right. Pure, so the fit can be tested at the sizes that matter.
 */
record ReviewPaneLayout(Rect panel, Rect list, Rect preview, Rect side, List<Button> buttons, Rect status) {

    /** One button and where it is. */
    record Button(ReviewAction action, Rect rect) {}

    static final int ROW_H = EditorDetailPane.ROW_H;
    static final int VOTE_H = 20;
    static final int LINE_H = 10;
    static final int GAP = 2;
    /** Kept clear either side of a button's word. */
    static final int TEXT_PAD = 3;
    /** Title and maker, above the buttons. */
    static final int HEADING_H = LINE_H * 2 + GAP * 2;
    private static final double LIST_SHARE = 0.28;
    private static final double SIDE_SHARE = 0.28;
    private static final int COLUMN_MIN_W = 100;
    private static final int COLUMN_MAX_W = 200;
    /** Each column is on a panel of its own, which reaches a pixel past it on every side. */
    private static final int COLUMN_GAP = InventoryEditorLayout.GAP + 2;

    /**
     * The view takes the tabs' row as well as the panel's, since it has no tabs.
     *
     * @param nextTextW how wide Next is written in this language, in font pixels
     */
    static ReviewPaneLayout of(int width, int height, boolean kid, boolean seeing, int nextTextW) {
        InventoryEditorLayout base = InventoryEditorLayout.of(width, height);
        Rect panel = new Rect(base.panel().x(), base.tabs().y(), base.panel().w(),
            Math.max(0, base.panel().bottom() - base.tabs().y()));
        Rect inner = panel.inset(InventoryEditorLayout.PAD);
        int listW = column(inner.w(), LIST_SHARE);
        int sideW = column(inner.w(), SIDE_SHARE);
        Rect list = new Rect(inner.x(), inner.y(), listW, inner.h());
        Rect side = new Rect(inner.right() - sideW, inner.y(), sideW, inner.h());
        int middleX = list.right() + COLUMN_GAP;
        Rect preview = new Rect(middleX, inner.y(), Math.max(0, side.x() - COLUMN_GAP - middleX), inner.h());
        List<Button> buttons = buttons(side, kid, seeing, nextTextW);
        int statusTop = buttons.get(buttons.size() - 1).rect().bottom() + GAP * 2;
        Rect status = new Rect(side.x(), statusTop, side.w(), Math.max(0, side.bottom() - statusTop));
        return new ReviewPaneLayout(panel, list, preview, side, buttons, status);
    }

    private static int column(int width, double share) {
        return Math.max(COLUMN_MIN_W, Math.min(COLUMN_MAX_W, (int) Math.round(width * share)));
    }

    private static List<Button> buttons(Rect side, boolean kid, boolean seeing, int nextTextW) {
        List<Button> out = new ArrayList<>();
        int y = side.y() + HEADING_H;
        for (List<ReviewAction> row : rows(side.w(), kid, seeing, nextTextW)) {
            int votes = (int) row.stream().filter(ReviewAction::isVote).count();
            int h = votes > 0 ? VOTE_H : ROW_H;
            int words = row.size() - votes;
            int cell = words == 0 ? 0 : (side.w() - votes * VOTE_H - GAP * (row.size() - 1)) / words;
            int x = side.x();
            for (int i = 0; i < row.size(); i++) {
                boolean vote = row.get(i).isVote();
                // The last word takes what the division left over, so every row of them ends on the same edge.
                int w = vote ? VOTE_H : i == row.size() - 1 ? side.right() - x : cell;
                out.add(new Button(row.get(i), new Rect(x, y, w, h)));
                x += w + GAP;
            }
            y += h + GAP;
        }
        return List.copyOf(out);
    }

    /** The rows of buttons, with Next on one of its own under the votes where it is too long to stand beside them. */
    private static List<List<ReviewAction>> rows(int width, boolean kid, boolean seeing, int nextTextW) {
        List<List<ReviewAction>> out = new ArrayList<>();
        for (List<ReviewAction> row : ReviewControls.rows(kid, seeing)) {
            List<ReviewAction> votes = row.stream().filter(ReviewAction::isVote).toList();
            int left = width - votes.size() * (VOTE_H + GAP) - TEXT_PAD * 2;
            if (votes.isEmpty() || nextTextW <= left) {
                out.add(row);
            } else {
                out.add(votes);
                out.add(row.stream().filter(action -> !action.isVote()).toList());
            }
        }
        return out;
    }

    /** How many builds the list shows at once. */
    int visibleRows() {
        return list.h() / ROW_H;
    }

    /** {@code first} kept to where the list still fills its column. */
    int clampScroll(int first, int count) {
        return Math.max(0, Math.min(first, count - visibleRows()));
    }

    /** The first row to show so that row {@code index} is in sight, moving no further than that takes. */
    int scrollTo(int index, int first, int count) {
        if (index < 0) return clampScroll(first, count);
        int least = index - visibleRows() + 1;
        return clampScroll(Math.max(least, Math.min(first, index)), count);
    }

    Rect rowRect(int shownAt) {
        return new Rect(list.x(), list.y() + shownAt * ROW_H, list.w(), ROW_H - 1);
    }

    /** Which build is under the point with the list scrolled to {@code first}, or -1. */
    int rowAt(double x, double y, int first, int count) {
        if (!list.contains(x, y)) return -1;
        int shownAt = (int) (y - list.y()) / ROW_H;
        int index = first + shownAt;
        return shownAt < visibleRows() && index < count ? index : -1;
    }

    Optional<ReviewAction> buttonAt(double x, double y) {
        return buttons.stream().filter(button -> button.rect().contains(x, y)).map(Button::action).findFirst();
    }
}
