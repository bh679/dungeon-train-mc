package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.client.render.archivebot.ArchiveBotFaces;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveIntroTest {

    @Test
    void phasesRunFaceLoadingOutThenIn() {
        assertEquals(ArchiveIntro.Phase.FACE, ArchiveIntro.phase(0));
        assertEquals(ArchiveIntro.Phase.FACE, ArchiveIntro.phase(ArchiveIntro.FACE_MS - 1));
        assertEquals(ArchiveIntro.Phase.LOADING, ArchiveIntro.phase(ArchiveIntro.FACE_MS));
        assertEquals(ArchiveIntro.Phase.DISSOLVE_OUT, ArchiveIntro.phase(ArchiveIntro.OUT_FROM_MS));
        assertEquals(ArchiveIntro.Phase.DISSOLVE_IN, ArchiveIntro.phase(ArchiveIntro.IN_FROM_MS));
        assertEquals(ArchiveIntro.Phase.DONE, ArchiveIntro.phase(ArchiveIntro.TOTAL_MS));
    }

    @Test
    void theFaceBlinksOnceThenTheMenuFacePlays() {
        assertEquals(new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.IDLE1, 0), ArchiveIntro.frame(100));
        assertEquals(new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.IDLE1, 1), ArchiveIntro.frame(ArchiveIntro.BLINK_FROM_MS));
        assertEquals(new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.IDLE1, 0), ArchiveIntro.frame(ArchiveIntro.BLINK_TO_MS));
        for (long ms = 0; ms < ArchiveIntro.LOADING_MS; ms += 30) {
            assertEquals(ArchiveBotFaces.Face.MENU.frameAt(ms), ArchiveIntro.frame(ArchiveIntro.FACE_MS + ms).frame());
        }
        assertEquals(ArchiveBotFaces.Face.MENU, ArchiveIntro.frame(ArchiveIntro.TOTAL_MS - 1).face());
    }

    @Test
    void theFaceGoesToBlackThenTheScreenComesIn() {
        assertGrowsAndFinishes(ArchiveIntro.OUT_FROM_MS, (c, r, ms) -> ArchiveIntro.faceGone(c, r, 42, ms));
        assertGrowsAndFinishes(ArchiveIntro.IN_FROM_MS, (c, r, ms) -> ArchiveIntro.screenShown(c, r, 42, ms));
        // The screen starts coming in only once the face is all black.
        assertEquals(0, count(ArchiveIntro.IN_FROM_MS - 1, (c, r, ms) -> ArchiveIntro.screenShown(c, r, 42, ms)));
        assertEquals(ArchiveIntro.ROWS * ArchiveIntro.COLS,
            count(ArchiveIntro.IN_FROM_MS, (c, r, ms) -> ArchiveIntro.faceGone(c, r, 42, ms)));
    }

    private interface Cell {
        boolean test(int col, int row, long ms);
    }

    private static int count(long ms, Cell cell) {
        int n = 0;
        for (int r = 0; r < ArchiveIntro.ROWS; r++) {
            for (int c = 0; c < ArchiveIntro.COLS; c++) if (cell.test(c, r, ms)) n++;
        }
        return n;
    }

    private static void assertGrowsAndFinishes(long start, Cell cell) {
        int all = ArchiveIntro.ROWS * ArchiveIntro.COLS;
        assertEquals(0, count(start - 1, cell));
        int before = 0;
        for (long ms = start; ms <= start + ArchiveIntro.DISSOLVE_MS; ms += 10) {
            int n = count(ms, cell);
            assertTrue(n >= before, "never goes back");
            before = n;
        }
        assertEquals(all, before);
        int half = count(start + ArchiveIntro.DISSOLVE_MS / 2, cell);
        assertTrue(half > all / 4 && half < all * 3 / 4, "about half at the middle: " + half);
    }

    @Test
    void afterAGiftTheHeartReplacesTheLoadingLines() {
        ArchiveBotFaces.Frame heart = new ArchiveBotFaces.Frame(ArchiveBotFaces.Face.HAPPY, ArchiveBotFaces.HEART_FRAME);
        assertEquals(ArchiveBotFaces.Face.IDLE1, ArchiveIntro.frame(100, true).face());
        assertEquals(heart, ArchiveIntro.frame(ArchiveIntro.FACE_MS, true));
        assertEquals(heart, ArchiveIntro.frame(ArchiveIntro.OUT_FROM_MS - 1, true));
        assertEquals(ArchiveBotFaces.Face.MENU, ArchiveIntro.frame(ArchiveIntro.FACE_MS, false).face());
    }
}
