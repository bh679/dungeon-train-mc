package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.perks.PerkTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which links the Perks menu draws as dashes ({@link LinkPainter#dashed}). */
class LinkPainterTest {

    private static final PerkTree.Link CHORD = new PerkTree.Link("health", "damage", PerkTree.LinkKind.CROSS, false);
    private static final PerkTree.Link REQ = new PerkTree.Link("root", "health", PerkTree.LinkKind.REQ, false);

    @Test
    @DisplayName("a chord is solid only once it went solid and both its ends hold points")
    void chord() {
        assertFalse(LinkPainter.dashed(CHORD, true, Set.of(CHORD)));
        assertTrue(LinkPainter.dashed(CHORD, true, Set.of()), "active, but a solid way was there first");
        assertTrue(LinkPainter.dashed(CHORD, false, Set.of(CHORD)), "its points have drained on death");
    }

    @Test
    @DisplayName("a requirement link is always solid")
    void requirementAlwaysSolid() {
        assertFalse(LinkPainter.dashed(REQ, false, Set.of()));
        assertFalse(LinkPainter.dashed(REQ, true, Set.of()));
    }
}
