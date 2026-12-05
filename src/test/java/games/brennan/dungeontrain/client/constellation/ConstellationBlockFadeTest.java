package games.brennan.dungeontrain.client.constellation;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationBlockFadeTest {

    private static final ConstellationOcclusion.Hidden A = new ConstellationOcclusion.Hidden(null, 1L);
    private static final ConstellationOcclusion.Hidden B = new ConstellationOcclusion.Hidden(null, 2L);

    @Test
    void hidesAtOnce() {
        Map<ConstellationOcclusion.Hidden, Float> m = ConstellationBlockFade.step(Map.of(), List.of(A), 0f);
        assertEquals(Map.of(A, 1f), m, "hidden whole the frame it is in the way, even with no time passed");
    }

    @Test
    void showsAgainAtOnce() {
        Map<ConstellationOcclusion.Hidden, Float> m = ConstellationBlockFade.step(Map.of(A, 1f), List.of(B), 0.01f);
        assertEquals(Map.of(B, 1f), m, "A shows the frame it leaves the way; B hides whole");
    }

    @Test
    void fadeStepsGroupByStrengthAndDropZero() {
        Map<Float, List<ConstellationOcclusion.Hidden>> steps =
            ConstellationSky.fadeSteps(Map.of(A, 1f, B, 0.5f, new ConstellationOcclusion.Hidden(null, 3L), 0.01f));
        assertEquals(2, steps.size());
        assertEquals(List.of(A), steps.get(1f));
        assertEquals(List.of(B), steps.get(0.5f));
    }

    @Test
    void settledOnlyWhenEveryBlockInTheWayIsWholeAndNothingElseFades() {
        assertTrue(ConstellationBlockFade.settled(Map.of(A, 1f), List.of(A)));
        assertFalse(ConstellationBlockFade.settled(Map.of(A, 0.9f), List.of(A)));
        assertFalse(ConstellationBlockFade.settled(Map.of(A, 1f, B, 0.3f), List.of(A)));
        assertFalse(ConstellationBlockFade.settled(Map.of(A, 1f), List.of(A, B)));
    }

    @Test
    void aSettledFadeKeepsItsMapUntilTheListChanges() {
        ConstellationBlockFade.clear();
        try {
            List<ConstellationOcclusion.Hidden> inTheWay = List.of(A);
            ConstellationBlockFade.advance(inTheWay, 1f);
            Map<ConstellationOcclusion.Hidden, Float> whole = ConstellationBlockFade.levels();
            ConstellationBlockFade.advance(inTheWay, 0.1f);
            assertSame(whole, ConstellationBlockFade.levels());
            ConstellationBlockFade.advance(List.of(B), 0.1f);
            assertEquals(Map.of(B, 1f), ConstellationBlockFade.levels());
        } finally {
            ConstellationBlockFade.clear();
        }
    }
}
