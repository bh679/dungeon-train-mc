package games.brennan.dungeontrain.client.archivebot;

import games.brennan.dungeontrain.archivebot.archive.ArchiveState;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArchiveNavBarTest {

    @Test
    void fullSizeWhenItFits() {
        assertEquals(1f, ArchiveNavBar.scale(List.of(20, 30), 200));
    }

    @Test
    void shrinksToFitButNeverBelowTheFloor() {
        List<Integer> widths = List.of(40, 60, 70, 50, 50, 30, 40, 40, 30);
        float s = ArchiveNavBar.scale(widths, 380);
        assertTrue(s < 1f);
        assertTrue(ArchiveNavBar.total(widths, s) <= 380);
        assertEquals(ArchiveNavBar.MIN_SCALE, ArchiveNavBar.scale(widths, 10));
    }

    @Test
    void durationsAndCountsRead() {
        assertEquals("2:08:23", ArchiveFormat.duration(7703));
        assertEquals("4:05", ArchiveFormat.duration(245));
        assertEquals("18,044", ArchiveFormat.value(new ArchiveState.Stat("distance", 18044, ArchiveState.Unit.BLOCKS)));
    }

    @Test
    void cornersCurveInAndStraightenOut() {
        int r = ArchiveFrame.GLASS_RADIUS;
        assertTrue(ArchiveCanvas.cornerInset(0, r) > ArchiveCanvas.cornerInset(r / 2, r));
        assertEquals(0, ArchiveCanvas.cornerInset(r, r));
        assertEquals(0, ArchiveCanvas.cornerInset(5, 0));
        for (int dy = 1; dy < r; dy++) {
            assertTrue(ArchiveCanvas.cornerInset(dy, r) <= ArchiveCanvas.cornerInset(dy - 1, r));
        }
    }
}
