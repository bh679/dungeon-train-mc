package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class FootRowLayoutTest {

    private static final int X = 11, GAP = 4, PAD_RIGHT = 14;

    @Test
    @DisplayName("chips that fit left of the centred line leave it centred")
    void centredWhenRoom() {
        FootRowLayout.Placement p = FootRowLayout.place(X, 840, 854, 120, 72, 300, GAP);
        assertEquals((854 - 300) / 2, p.reasonX());
        assertEquals(p.reasonX() - GAP, p.chipRight());
        assertFalse(p.reasonAbove());
    }

    @Test
    @DisplayName("wide chips push the line right, just past them")
    void slidesRight() {
        // Bonus Blocks rank 10 with the preview hovered, en_us at GUI scale 2
        FootRowLayout.Placement p = FootRowLayout.place(X, 840, 854, 330, 198, 260, GAP);
        assertEquals(X + 330 + GAP, p.reasonX());
        assertEquals(1F, p.reasonScale());
    }

    @Test
    @DisplayName("no room for both at full size: the chips shrink and the line sits flush right")
    void flushRight() {
        FootRowLayout.Placement p = FootRowLayout.place(X, 413, 427, 220, 132, 250, GAP);
        assertEquals(413 - 250, p.reasonX());
        assertEquals(p.reasonX() - GAP, p.chipRight());
        assertFalse(p.reasonAbove());
    }

    @Test
    @DisplayName("a little short of room: both shrink and share the row")
    void bothShrink() {
        // de_de at 427 wide: chips at their floor, the line a little smaller, flush right
        FootRowLayout.Placement p = FootRowLayout.place(X, 402, 427, 220, 132, 300, GAP);
        assertFalse(p.reasonAbove());
        assertTrue(p.reasonScale() < 1F && p.reasonScale() >= FootRowLayout.MIN_SHARED_SCALE);
        assertEquals(X + 132 + GAP, p.reasonX());
        assertEquals(p.reasonX() - GAP, p.chipRight());
    }

    @Test
    @DisplayName("no room to share the row: the line goes above, the chips keep the whole row")
    void above() {
        FootRowLayout.Placement p = FootRowLayout.place(X, 306, 320, 220, 132, 340, GAP);
        assertTrue(p.reasonAbove());
        assertEquals(306, p.chipRight());
        assertEquals(X, p.reasonX());
        assertTrue(p.reasonScale() < 1F && p.reasonScale() >= FootRowLayout.MIN_REASON_SCALE);
    }

    @Test
    @DisplayName("across every width, the chips and the line never overlap and the line stays in bounds")
    void neverOverlaps() {
        for (int screenW = 320; screenW <= 1000; screenW += 7) {
            int right = screenW - PAD_RIGHT;
            for (int chipW = 0; chipW <= 600; chipW += 9) {
                int chipMinW = (int) Math.ceil(chipW * 0.6);
                for (int reasonW = 1; reasonW <= 500; reasonW += 11) {
                    FootRowLayout.Placement p = FootRowLayout.place(X, right, screenW, chipW, chipMinW, reasonW, GAP);
                    String at = "screenW=" + screenW + " chipW=" + chipW + " reasonW=" + reasonW + " -> " + p;
                    if (p.reasonAbove()) {
                        if (p.chipRight() != right) fail("chips lose the row " + at);
                        continue;
                    }
                    if (p.reasonX() < X) fail("line starts before the bar's content " + at);
                    if (p.reasonX() + reasonW * p.reasonScale() > right + 0.01) fail("line runs past the right " + at);
                    if (p.reasonScale() < FootRowLayout.MIN_SHARED_SCALE) fail("line too small beside the chips " + at);
                    if (chipW > 0 && p.chipRight() + GAP > p.reasonX()) fail("chips may reach the line " + at);
                    if (p.chipRight() - X < chipMinW) fail("chips squeezed below their floor " + at);
                }
            }
        }
    }
}
