package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which links the Perks menu draws as dashes ({@link LinkPainter#dashed}). */
class LinkPainterTest {

    @Test
    @DisplayName("a chord is dashed until both its ends are active, then solid")
    void chordGoesSolidOnceActive() {
        assertTrue(LinkPainter.dashed(PerkTree.LinkKind.CROSS, false));
        assertFalse(LinkPainter.dashed(PerkTree.LinkKind.CROSS, true));
    }

    @Test
    @DisplayName("a requirement link is always solid")
    void requirementAlwaysSolid() {
        assertFalse(LinkPainter.dashed(PerkTree.LinkKind.REQ, false));
        assertFalse(LinkPainter.dashed(PerkTree.LinkKind.REQ, true));
    }
}
