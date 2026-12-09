package games.brennan.dungeontrain.version;

import games.brennan.dungeontrain.client.version.compare.FullSemver;
import games.brennan.dungeontrain.client.version.compare.Platform;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MinimumVersionTest {

    private static FullSemver v(String s) {
        return FullSemver.parse(s).orElseThrow();
    }

    @ParameterizedTest(name = "{0} below {1} == {2}")
    @CsvSource({
        "0.2249.0, 0.2250.0, true",
        "0.2250.0, 0.2250.0, false",
        // Cascade patch ticks of the floor's release are at the floor, not above or below it.
        "0.2250.7, 0.2250.0, false",
        "0.2249.9, 0.2250.0, true",
        "0.2251.0, 0.2250.0, false",
        "1.0.0, 0.2250.0, false",
        "0.9999.0, 1.0.0, true",
    })
    void belowComparesMajorMinor(String installed, String floor, boolean expected) {
        assertEquals(expected, MinimumVersion.isBelow(Optional.of(v(installed)), v(floor)));
    }

    @Test
    void noFloorOrUnreadableVersionIsNeverBelow() {
        assertEquals(false, MinimumVersion.isBelow(Optional.of(v("0.1.0")), null));
        assertEquals(false, MinimumVersion.isBelow(Optional.empty(), v("0.2250.0")));
    }

    @Test
    void parsesBothFloors() {
        MinimumVersion.Floors f = MinimumVersion.parse("{\"modrinth\":\"0.2250.0\",\"curseforge\":\"0.2246.0\"}").orElseThrow();
        assertEquals(v("0.2250.0"), f.forPlatform(Platform.MODRINTH));
        assertEquals(v("0.2246.0"), f.forPlatform(Platform.CURSEFORGE));
        assertEquals(v("0.2246.0"), f.lowest());
    }

    @Test
    void nullOrMissingFloorsMeanNone() {
        MinimumVersion.Floors f = MinimumVersion.parse("{\"modrinth\":null}").orElseThrow();
        assertNull(f.modrinth());
        assertNull(f.curseforge());
        assertNull(f.lowest());
    }

    @Test
    void oneFloorIsTheLowest() {
        assertEquals(v("0.2250.0"), new MinimumVersion.Floors(v("0.2250.0"), null).lowest());
        assertEquals(v("0.2246.0"), new MinimumVersion.Floors(null, v("0.2246.0")).lowest());
    }

    @Test
    void malformedAnswersAreRejected() {
        assertTrue(MinimumVersion.parse(null).isEmpty());
        assertTrue(MinimumVersion.parse("").isEmpty());
        assertTrue(MinimumVersion.parse("[1,2]").isEmpty());
        assertTrue(MinimumVersion.parse("<html>502</html>").isEmpty());
    }

    @Test
    void cacheRoundTrips(@TempDir Path dir) {
        Path file = dir.resolve(MinimumVersion.CACHE_FILE);
        MinimumVersion.Floors f = new MinimumVersion.Floors(v("0.2250.0"), v("0.2246.0"));
        MinimumVersion.writeCache(file, f);
        assertEquals(f, MinimumVersion.readCache(file));
    }

    @Test
    void missingOrCorruptCacheIsNoFloor(@TempDir Path dir) throws Exception {
        Path file = dir.resolve(MinimumVersion.CACHE_FILE);
        assertEquals(MinimumVersion.Floors.NONE, MinimumVersion.readCache(file));
        Files.writeString(file, "not json");
        assertEquals(MinimumVersion.Floors.NONE, MinimumVersion.readCache(file));
    }
}
