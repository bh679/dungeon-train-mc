package games.brennan.dungeontrain.compat.photo.album;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CarriedPhotoSweepTest {

    private static final long NOW = 1_000L * CarriedPhotoSweep.MAX_AGE_MS;
    private static final long OLD = NOW - CarriedPhotoSweep.MAX_AGE_MS - 1;
    private static final long YOUNG = NOW - CarriedPhotoSweep.MAX_AGE_MS + 1;

    @Test
    @DisplayName("only old pictures nothing waits for are removed")
    void removesOnlyOldUnheld() {
        Map<String, Long> files = Map.of("old-free", OLD, "old-held", OLD, "young-free", YOUNG);
        assertEquals(List.of("old-free"), CarriedPhotoSweep.toDelete(files, Set.of("old-held"), NOW));
    }

    @Test
    @DisplayName("nothing to remove when every picture is young or held")
    void keepsEverythingElse() {
        assertEquals(List.of(), CarriedPhotoSweep.toDelete(Map.of("a", YOUNG, "b", OLD), Set.of("b"), NOW));
        assertEquals(List.of(), CarriedPhotoSweep.toDelete(Map.of(), Set.of(), NOW));
    }
}
