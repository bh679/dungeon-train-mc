package games.brennan.dungeontrain.compat.photo.album;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ExposureIdGuardTest {

    @Test
    void freeIdIsKept() {
        assertEquals("Dev_1431", ExposureIdGuard.unique("Dev_1431", Set.of("Dev_9")::contains));
    }

    @Test
    void heldIdGetsFirstFreeSuffix() {
        Set<String> held = Set.of("Dev_1431", "Dev_1431_dt1");
        assertEquals("Dev_1431_dt2", ExposureIdGuard.unique("Dev_1431", held::contains));
    }

    @Test
    void givesUpAfterMaxTries() {
        assertEquals("Dev_1", ExposureIdGuard.unique("Dev_1", id -> true));
    }
}
