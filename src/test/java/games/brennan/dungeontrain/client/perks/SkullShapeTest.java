package games.brennan.dungeontrain.client.perks;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shape of a head in a slot. */
final class SkullShapeTest {

    @Test
    @DisplayName("six-sided: pointed top and bottom, straight sides, clear corners")
    void sixSided() {
        assertTrue(SkullShape.inside(8, 2.3) && SkullShape.inside(8, 14.6));
        assertFalse(SkullShape.inside(8, 2) || SkullShape.inside(8, 15));
        assertTrue(SkullShape.inside(2.5, 8) && SkullShape.inside(13.5, 8));
        assertFalse(SkullShape.inside(2, 8) || SkullShape.inside(14, 8));
        assertFalse(SkullShape.inside(3, 3) || SkullShape.inside(13, 14));
    }

    @Test
    @DisplayName("the same on both sides")
    void mirrored() {
        boolean[] shape = SkullShape.shape(64);
        for (int i = 0; i < shape.length; i++) assertEquals(shape[i], shape[i / 64 * 64 + 63 - i % 64]);
    }
}
