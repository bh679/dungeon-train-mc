package games.brennan.dungeontrain.spawn;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SealedSpawnStartsTest {

    @Test
    @DisplayName("a start sealed all around is ended")
    void sealedEverywhere() {
        assertTrue(SealedSpawnStarts.sealedAcross(1000, x -> true));
    }

    @Test
    @DisplayName("a start in open world runs, whatever is beside it")
    void openStart() {
        assertFalse(SealedSpawnStarts.sealedAcross(1000, x -> false));
        assertFalse(SealedSpawnStarts.sealedAcross(1000, x -> x != 1000));
    }

    @Test
    @DisplayName("a sealed start within drift of real ground still runs, on either side")
    void nearAnEdge() {
        int edge = 1000;
        assertFalse(SealedSpawnStarts.sealedAcross(edge - 10, x -> x < edge));
        assertFalse(SealedSpawnStarts.sealedAcross(edge + 10, x -> x > edge));
        assertTrue(SealedSpawnStarts.sealedAcross(edge - SealedSpawnStarts.DRIFT - 1, x -> x < edge));
        assertTrue(SealedSpawnStarts.sealedAcross(edge + SealedSpawnStarts.DRIFT + 1, x -> x > edge));
    }
}
