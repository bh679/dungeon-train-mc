package games.brennan.dungeontrain.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** {@link SaveFileOpenOptions}: the truncate goes only where it would change nothing. */
final class SaveFileOpenOptionsTest {

    /** What {@code NbtIo} opens with. */
    private static final OpenOption[] VANILLA = {
        StandardOpenOption.SYNC, StandardOpenOption.WRITE, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING
    };

    private static final List<OpenOption> WITHOUT_TRUNCATE =
        List.of(StandardOpenOption.SYNC, StandardOpenOption.WRITE, StandardOpenOption.CREATE);

    @Test
    @DisplayName("a file that is not there yet opens without the truncate")
    void absent(@TempDir Path dir) {
        assertEquals(WITHOUT_TRUNCATE, List.of(SaveFileOpenOptions.forWrite(dir.resolve("new.dat"), VANILLA)));
    }

    @Test
    @DisplayName("an empty file (a fresh temp file) opens without the truncate")
    void empty(@TempDir Path dir) throws IOException {
        Path file = Files.createTempFile(dir, "level", ".dat");
        assertEquals(WITHOUT_TRUNCATE, List.of(SaveFileOpenOptions.forWrite(file, VANILLA)));
    }

    @Test
    @DisplayName("a file that holds anything keeps vanilla's options, the very same array")
    void holdsBytes(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("old.dat");
        Files.write(file, new byte[] {1, 2, 3});
        assertSame(VANILLA, SaveFileOpenOptions.forWrite(file, VANILLA));
    }

    @Test
    @DisplayName("written with the options handed back, a longer old file never leaves a tail")
    void noStaleTail(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("chest.dat.tmp");
        Files.write(file, new byte[100]);
        try (OutputStream out = Files.newOutputStream(file, SaveFileOpenOptions.forWrite(file, VANILLA))) {
            out.write(new byte[] {7, 8});
        }
        assertArrayEquals(new byte[] {7, 8}, Files.readAllBytes(file));
    }
}
