package games.brennan.dungeontrain.client.archivebot;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveReverseLayoutTest {

    @Test
    void tilesStayInsideTheirPart() {
        for (int[] size : new int[][] {{138, 124}, {200, 124}, {60, 60}, {300, 200}}) {
            int cols = ArchiveReversePane.columns(size[0]);
            int rows = ArchiveReversePane.rows(size[1]);
            assertTrue(cols >= 1 && rows >= 1);
            if (cols > 1) assertTrue(cols * (ArchiveReversePane.TILE_W + ArchiveReversePane.GAP) - ArchiveReversePane.GAP <= size[0]);
            if (rows > 1) assertTrue(ArchiveReversePane.TOP + rows * (ArchiveReversePane.TILE_H + ArchiveReversePane.GAP)
                - ArchiveReversePane.GAP <= size[1] - ArchiveReversePane.FOOT);
        }
        assertEquals(2, ArchiveReversePane.columns(138));
        assertEquals(3, ArchiveReversePane.rows(124));
    }

    @Test
    void aCardsTitleIsCentredWhateverThePriceTakes() {
        assertEquals(35, ArchiveResetCards.centredTop(100, 30, 88));
        assertEquals(35, ArchiveResetCards.centredTop(100, 30, 80), "two price lines don't move it");
        assertEquals(18, ArchiveResetCards.centredTop(60, 20, 40), "unless it would touch them");
        assertEquals(4, ArchiveResetCards.centredTop(30, 28, 20), "never off the top");
    }

    @Test
    void aFitShowsEveryStar() {
        List<double[]> points = List.of(new double[] {400, 400}, new double[] {100, 700}, new double[] {720, 120});
        ArchiveStarView v = ArchiveStarView.fit(points, 138, 73, 9);
        for (double[] p : points) {
            assertTrue(Math.abs(v.sx(p[0])) <= 69 && Math.abs(v.sy(p[1])) <= 36.5);
        }
        assertEquals(ArchiveStarView.FIT_ZOOM, ArchiveStarView.fit(points.subList(0, 1), 138, 73, 9).zoom());
    }

    @Test
    void zoomingKeepsWhatIsUnderTheMouse() {
        ArchiveStarView v = new ArchiveStarView(400, 400, 0.2);
        double x = v.cx() + 20 / v.zoom();
        ArchiveStarView in = v.zoomed(ArchiveStarView.STEP, 20, 0, 800);
        assertEquals(20, in.sx(x), 1e-6);
        ArchiveStarView far = v;
        for (int i = 0; i < 50; i++) far = far.zoomed(ArchiveStarView.STEP, 0, 0, 800);
        assertEquals(ArchiveStarView.MAX_ZOOM, far.zoom());
    }

    @Test
    void aDragNeverLosesTheTree() {
        ArchiveStarView v = new ArchiveStarView(400, 400, 0.2).dragged(5000, -5000, 800);
        assertEquals(0, v.cx());
        assertEquals(800, v.cy());
    }
}
