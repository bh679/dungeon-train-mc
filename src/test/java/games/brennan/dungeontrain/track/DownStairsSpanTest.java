package games.brennan.dungeontrain.track;

import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The X span recorded for a down-stairs site: its 3-wide shaft, widened by its platform. */
final class DownStairsSpanTest {

    @Test
    @DisplayName("no platform: the 3-wide shaft around the centre")
    void shaftOnly() {
        assertEquals(99, TrackGenerator.downStairsMinX(100, Optional.empty()));
        assertEquals(101, TrackGenerator.downStairsMaxX(100, Optional.empty()));
    }

    @Test
    @DisplayName("a platform wider than the shaft widens the span both ways")
    void platformWidens() {
        Optional<BoundingBox> p = Optional.of(new BoundingBox(84, 40, 10, 115, 47, 13));
        assertEquals(84, TrackGenerator.downStairsMinX(100, p));
        assertEquals(115, TrackGenerator.downStairsMaxX(100, p));
    }

    @Test
    @DisplayName("a platform narrower than the shaft keeps the shaft's span")
    void narrowPlatformKeepsShaft() {
        Optional<BoundingBox> p = Optional.of(new BoundingBox(100, 40, 10, 100, 41, 12));
        assertEquals(99, TrackGenerator.downStairsMinX(100, p));
        assertEquals(101, TrackGenerator.downStairsMaxX(100, p));
    }
}
