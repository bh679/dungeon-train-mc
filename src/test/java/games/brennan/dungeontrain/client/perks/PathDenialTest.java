package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkBlockingPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PathDenialTest {

    private static final long AT = 10_000;
    private static final PathDenial D = new PathDenial(
        new PerkBlockingPath(List.of("totem", "haste", "speed", "root"), List.of("haste", "speed")), AT);

    @Test
    @DisplayName("only the stars the path still needs flash, never its ends")
    void blockersFlash() {
        long peak = AT + PathDenial.FLASH_MS / PathDenial.FLASHES / 2;
        assertEquals(1.0, D.flash("haste", peak), 1e-9);
        assertEquals(1.0, D.flash("speed", peak), 1e-9);
        assertEquals(0.0, D.flash("totem", peak), "the perk clicked doesn't flash");
        assertEquals(0.0, D.flash("root", peak), "nor the open star the path ends on");
    }

    @Test
    @DisplayName("the flash blinks FLASHES times and then stops")
    void flashBlinks() {
        long blink = PathDenial.FLASH_MS / PathDenial.FLASHES;
        assertEquals(0.0, D.flash("haste", AT), 1e-9);
        assertEquals(0.0, D.flash("haste", AT + blink), 1e-9, "dark between blinks");
        assertTrue(D.flash("haste", AT + blink + blink / 2) > 0.99);
        assertEquals(0.0, D.flash("haste", AT + PathDenial.FLASH_MS));
        assertEquals(0.0, D.flash("haste", AT - 1), "nothing before it happened");
    }

    @Test
    @DisplayName("the path's lines are red, either way round, then fade back")
    void redLines() {
        assertEquals(1.0, D.red("haste", "totem", AT));
        assertEquals(1.0, D.red("speed", "haste", AT + PathDenial.RED_HOLD_MS - 1));
        double half = D.red("root", "speed", AT + (PathDenial.RED_HOLD_MS + PathDenial.RED_MS) / 2);
        assertEquals(0.5, half, 1e-9);
        assertEquals(0.0, D.red("root", "speed", AT + PathDenial.RED_MS));
        assertEquals(0.0, D.red("root", "haste", AT), "not a line on the path");
        assertEquals(0.0, D.red("totem", "speed", AT), "two path stars, but no line between them on it");
    }

    @Test
    @DisplayName("path refusal keys are told apart from the rest")
    void keys() {
        assertTrue(PathDenial.isPathKey("gui.dungeontrain.perks.card.needs_path"));
        assertTrue(PathDenial.isPathKey("gui.dungeontrain.perks.card.needs_active_path"));
        assertTrue(PathDenial.isActiveKey("gui.dungeontrain.perks.card.needs_active_path"));
        assertFalse(PathDenial.isActiveKey("gui.dungeontrain.perks.card.needs_path"));
        assertFalse(PathDenial.isPathKey("gui.dungeontrain.perks.refused.points"));
        assertFalse(PathDenial.isPathKey(null));
        assertTrue(PathDenial.isPathKey(PathDenial.SUPPORT_KEY), "too little support shows on the stars too");
        assertFalse(PathDenial.isActiveKey(PathDenial.SUPPORT_KEY), "it doesn't say which kind of point");
    }

    @Test
    @DisplayName("a red class (Knight) flashes another colour; every other class flashes red")
    void redClassFlashesAlt() {
        assertEquals(PathDenial.ALT, PathDenial.flashRgb(0xFFD9534F), "Knight");
        assertEquals(PathDenial.ALT, PathDenial.flashRgb(0xFF000000 | PathDenial.RED), "red itself");
        // the other classes in tree.json, Lover pink and Tank orange included
        int[] others = {0xFFC9A7E0, 0xFFF08AA8, 0xFFE0C070, 0xFF8FC97A, 0xFFC7B08A, 0xFFE8956A, 0xFF7FB4F0,
            0xFFB0B8C8, 0xFF5FC8E0, 0xFFA07CFF};
        for (int c : others) assertEquals(PathDenial.RED, PathDenial.flashRgb(c), Integer.toHexString(c));
        assertEquals(PathDenial.RED, PathDenial.flashRgb(0xFF8E94A8), "locked grey");
        assertEquals(PathDenial.RED, PathDenial.flashRgb(0xFFE4B95A), "gold");
    }
}
