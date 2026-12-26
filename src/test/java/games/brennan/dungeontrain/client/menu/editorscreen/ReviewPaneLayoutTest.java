package games.brennan.dungeontrain.client.menu.editorscreen;

import games.brennan.dungeontrain.client.menu.editorscreen.InventoryEditorLayout.Rect;
import games.brennan.dungeontrain.client.review.ReviewAction;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The X menu's review view at the sizes the editor screen is held to. */
final class ReviewPaneLayoutTest {

    private static final int[][] SIZES = {{427, 240}, {640, 360}, {960, 540}};

    private static void inside(Rect outer, Rect inner, String what) {
        assertTrue(inner.x() >= outer.x() && inner.y() >= outer.y()
            && inner.right() <= outer.right() && inner.bottom() <= outer.bottom(), what + ": " + inner + " in " + outer);
    }

    @Test
    @DisplayName("the three columns fit side by side, clear of the hotbar, with room left for a status")
    void columns() {
        for (int[] size : SIZES) {
            ReviewPaneLayout l = ReviewPaneLayout.of(size[0], size[1], false, false);
            inside(l.panel(), l.list(), "list");
            inside(l.panel(), l.preview(), "preview");
            inside(l.panel(), l.side(), "side");
            assertTrue(l.list().right() < l.preview().x() && l.preview().right() < l.side().x());
            assertTrue(l.preview().w() >= l.list().w() / 2, "the model keeps a useful width");
            assertTrue(l.panel().bottom() <= size[1] - InventoryEditorLayout.HOTBAR_RESERVE);
            assertTrue(l.status().h() >= ReviewPaneLayout.LINE_H * 3);
        }
    }

    @Test
    @DisplayName("every button is in the side column and answers where it is drawn")
    void buttons() {
        for (int[] size : SIZES) {
            ReviewPaneLayout l = ReviewPaneLayout.of(size[0], size[1], false, true);
            for (ReviewPaneLayout.Button b : l.buttons()) {
                inside(l.side(), b.rect(), b.action().name());
                assertEquals(Optional.of(b.action()), l.buttonAt(b.rect().x(), b.rect().bottom() - 1));
            }
            assertEquals(Optional.empty(), l.buttonAt(l.side().x() + 1, l.side().y() + 1));
            assertEquals(ReviewAction.EXIT, l.buttons().get(l.buttons().size() - 1).action());
        }
    }

    @Test
    @DisplayName("the list scrolls only as far as it is long, and moves just enough to show a build")
    void scrolling() {
        ReviewPaneLayout l = ReviewPaneLayout.of(427, 240, false, false);
        int seen = l.visibleRows();
        assertTrue(seen > 5);
        assertEquals(0, l.clampScroll(5, seen - 1));
        assertEquals(10, l.clampScroll(99, seen + 10));
        assertEquals(0, l.scrollTo(seen - 1, 0, 100));
        assertEquals(1, l.scrollTo(seen, 0, 100));
        assertEquals(3, l.scrollTo(3, 20, 100));
        assertEquals(20, l.scrollTo(-1, 20, 100), "a build not on the list moves nothing");
    }

    @Test
    @DisplayName("a point on a row finds its build, scrolled or not, and nothing past the last")
    void rows() {
        ReviewPaneLayout l = ReviewPaneLayout.of(427, 240, false, false);
        Rect third = l.rowRect(2);
        assertEquals(2, l.rowAt(third.x() + 1, third.y() + 1, 0, 10));
        assertEquals(7, l.rowAt(third.x() + 1, third.y() + 1, 5, 10));
        assertEquals(-1, l.rowAt(third.x() + 1, third.y() + 1, 0, 2));
        assertEquals(-1, l.rowAt(l.list().right() + 1, third.y() + 1, 0, 10));
    }
}
