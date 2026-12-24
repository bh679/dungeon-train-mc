package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveLayoutTest {

    @Test
    void headKeepsItsShapeInAnyWindow() {
        for (int[] win : new int[][] {{427, 240}, {320, 240}, {640, 360}, {1000, 300}}) {
            int u = ArchiveFrame.unit(win[0], win[1]);
            assertTrue(u * ArchiveFrame.HEAD_W <= win[0] && u * ArchiveFrame.HEAD_H <= win[1], "fits " + win[0]);
        }
        assertEquals(ArchiveFrame.unit(427, 240), ArchiveFrame.unit(1000, 240));
    }

    @Test
    void screenCornersAreCutInSteps() {
        assertEquals(ArchiveFrame.GLASS_CUT, ArchiveFrame.cut(0, ArchiveFrame.GLASS_CUT));
        assertEquals(0, ArchiveFrame.cut(ArchiveFrame.GLASS_CUT, ArchiveFrame.GLASS_CUT));
    }

    @Test
    void menuFoldsToARail() {
        assertEquals(ArchiveSideMenu.RAIL, ArchiveSideMenu.width(false, 238));
        assertTrue(ArchiveSideMenu.width(true, 238) > ArchiveSideMenu.RAIL);
        assertTrue(ArchiveSideMenu.rowHeight(130) * (games.brennan.dungeontrain.archivebot.archive.ArchiveProgram.menu().size() + 2) <= 130);
    }

    @Test
    void gridsUseFewerColumnsWhenNarrow() {
        assertEquals(4, ArchiveViews.columns(300, 70, 4));
        assertEquals(2, ArchiveViews.columns(150, 70, 4));
        assertEquals(1, ArchiveViews.columns(40, 70, 4));
    }

    @Test
    void boardsPageWithoutLosingRows() {
        assertEquals(1, ArchiveBoardViews.pages(0, 6));
        assertEquals(1, ArchiveBoardViews.pages(6, 6));
        assertEquals(2, ArchiveBoardViews.pages(7, 6));
        assertEquals(0, ArchiveBoardViews.rowsPerBox(10, 13));
        assertTrue(ArchiveBoardViews.rowsPerBox(80, 18) > 3);
        assertEquals(1, ArchiveBoardViews.rowsPerPage(10));
    }

    @Test
    void durationsAndCountsRead() {
        assertEquals("2:08:23", ArchiveFormat.duration(7703));
        assertEquals("4:05", ArchiveFormat.duration(245));
        assertEquals("18,044", ArchiveFormat.value(new ArchiveState.Stat("distance", 18044, ArchiveState.Unit.BLOCKS)));
    }

    @Test
    void resetPagesFitALongBodyAndKeepTheirButtonsOnScreen() {
        int step = 9;
        int fixed = ArchiveResetView.TITLE + ArchiveResetView.GAP + ArchiveResetView.BUTTON;
        // The screen at GUI scale 4 is about 130 tall: the seven-line confirm text fits whole.
        assertTrue(ArchiveResetView.bodyLinesThatFit(130, step) >= 7);
        for (int h : new int[] {30, 60, 100, 130, 240}) {
            int lines = Math.min(7, ArchiveResetView.bodyLinesThatFit(h, step));
            int top = ArchiveResetView.blockTop(10, h, lines * step);
            assertTrue(top >= 10, "starts on the page at " + h);
            if (h >= fixed + step) assertTrue(top + fixed + lines * step <= 10 + h, "buttons on the page at " + h);
        }
        assertEquals(1, ArchiveResetView.bodyLinesThatFit(10, step));
        assertTrue(ArchiveResetView.bodyLinesThatFit(100, 0) >= 1);
    }

    @Test
    void resetPagesCentreTheirBlock() {
        int fixed = ArchiveResetView.TITLE + ArchiveResetView.GAP + ArchiveResetView.BUTTON;
        assertEquals(20, ArchiveResetView.blockTop(0, fixed + 27 + 40, 27));
        assertEquals(5, ArchiveResetView.blockTop(5, 10, 27));
    }
}
