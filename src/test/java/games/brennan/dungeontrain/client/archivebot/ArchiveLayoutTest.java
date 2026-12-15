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
}
