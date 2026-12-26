package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.client.review.ReviewAction;
import games.brennan.dungeontrain.client.review.ReviewControls;
import games.brennan.dungeontrain.net.ReviewStatePacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The review panel's layout, in panel-local block units (origin at the anchor, x right, y up). The renderer
 * draws it and the raycast hit-tests it, so the two can never disagree.
 *
 * <pre>
 *  Cozyroom
 *  by SharkishBlue
 *  [        Reroll Seed        ]
 *  [up][down][star][   Next   ]
 *  [          Comment          ]     not in Kid mode
 *  [  See Build  ][   Exit     ]
 *  Vote saved.
 * </pre>
 *
 * <p>The status hangs off the bottom and only ever makes the panel longer downward, so a message arriving
 * never moves a button out from under the crosshair.</p>
 */
public final class ReviewPanelLayout {

    /** One button and where it is. {@code answers} is whether a press on it does or says anything. */
    public record Button(ReviewAction action, double x1, double y1, double x2, double y2,
                         boolean enabled, boolean answers, boolean selected) {
        boolean contains(double x, double y) {
            return x >= x1 && x <= x2 && y >= y1 && y <= y2;
        }
    }

    /** The whole panel. {@code titleY}, {@code ownerY} and {@code statusY} are the middles of their first lines. */
    public record Layout(double x1, double y1, double x2, double y2, double titleY, double ownerY,
                         List<Button> buttons, double statusY, List<String> status) {}

    /** What is under a point: nothing, the panel itself, or a button that can be pressed. */
    public record Hit(boolean onPanel, Optional<ReviewAction> action) {
        public static final Hit NONE = new Hit(false, Optional.empty());
        static final Hit BACKDROP = new Hit(true, Optional.empty());
    }

    static final double HALF_W = 0.80;
    static final double PAD = 0.05;
    static final double GAP = 0.02;
    static final double ROW = 0.22;
    static final double TITLE_H = 0.15;
    static final double OWNER_H = 0.12;
    static final double STATUS_H = 0.09;
    /** Blocks per font pixel, for the title and buttons, and for the smaller lines. */
    static final double TEXT_SCALE = 0.010;
    static final double SMALL_SCALE = 0.0075;

    private ReviewPanelLayout() {}

    /** How wide a status line may be, in font pixels at {@link #SMALL_SCALE}. */
    static int statusWidth() {
        return (int) ((HALF_W - PAD) * 2 / SMALL_SCALE);
    }

    /** Half the height of the panel without its status: what stays centred on the anchor. */
    static double halfHeight(boolean kid) {
        int rows = ReviewControls.rows(kid, false).size();
        return (PAD * 2 + TITLE_H + OWNER_H + rows * (ROW + GAP)) / 2;
    }

    /** @param status the messages under the buttons, already broken to {@link #statusWidth} */
    static Layout build(ReviewStatePacket state, boolean seeing, List<String> status) {
        double top = halfHeight(state.kid());
        double titleY = top - PAD - TITLE_H / 2;
        double ownerY = top - PAD - TITLE_H - OWNER_H / 2;
        double y = top - PAD - TITLE_H - OWNER_H - GAP;
        List<Button> buttons = new ArrayList<>();
        for (List<ReviewAction> row : ReviewControls.rows(state.kid(), seeing)) {
            buttons.addAll(rowOf(row, y, state));
            y -= ROW + GAP;
        }
        double bottom = y + GAP - PAD;
        double statusY = y - STATUS_H / 2;
        if (!status.isEmpty()) bottom -= status.size() * STATUS_H + GAP;
        return new Layout(-HALF_W, bottom, HALF_W, top, titleY, ownerY, List.copyOf(buttons), statusY, List.copyOf(status));
    }

    /** One row, its top edge at {@code top}: square votes, and whatever else is in it sharing the rest. */
    private static List<Button> rowOf(List<ReviewAction> actions, double top, ReviewStatePacket state) {
        double left = -HALF_W + PAD;
        double width = (HALF_W - PAD) * 2;
        long votes = actions.stream().filter(ReviewAction::isVote).count();
        double word = (width - votes * ROW - GAP * (actions.size() - 1)) / Math.max(1, actions.size() - votes);
        List<Button> out = new ArrayList<>();
        double x = left;
        for (ReviewAction action : actions) {
            double w = action.isVote() ? ROW : word;
            out.add(new Button(action, x, top - ROW, x + w, top, ReviewControls.enabled(action, state),
                ReviewControls.answers(action, state), ReviewControls.selected(action, state)));
            x += w + GAP;
        }
        return out;
    }

    /** What is under panel-local ({@code x}, {@code y}). A button with nothing to say to a press is only panel. */
    static Hit hitFor(Layout layout, double x, double y) {
        if (x < layout.x1() || x > layout.x2() || y < layout.y1() || y > layout.y2()) return Hit.NONE;
        return layout.buttons().stream()
            .filter(button -> button.answers() && button.contains(x, y))
            .findFirst()
            .map(button -> new Hit(true, Optional.of(button.action())))
            .orElse(Hit.BACKDROP);
    }
}
