package games.brennan.dungeontrain.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;

/**
 * Drops {@code TRUNCATE_EXISTING} from a save file's open options when there is nothing to truncate.
 *
 * <p>Vanilla's {@code NbtIo} opens every file it writes with {@code SYNC, WRITE, CREATE,
 * TRUNCATE_EXISTING}. On Windows the truncate is its own call after the open ({@code SetEndOfFile}), and
 * with {@code SYNC} it waits for the disk, even for the brand new, empty temp file nearly every save
 * writes to: the server thread sat in it in 8 stall dumps of 16 to 24 Dec 2026. An empty or absent file
 * opens to the same result without it. A file that holds anything, or that can't be sized, keeps vanilla's
 * options untouched.</p>
 */
public final class SaveFileOpenOptions {

    private SaveFileOpenOptions() {}

    /** {@code options} for writing {@code file} from its start, without the truncate where it changes nothing. */
    public static OpenOption[] forWrite(Path file, OpenOption[] options) {
        if (!WholeFileOutputStream.isEnabled() || !nothingToTruncate(file)) return options;
        return Arrays.stream(options).filter(o -> o != StandardOpenOption.TRUNCATE_EXISTING).toArray(OpenOption[]::new);
    }

    private static boolean nothingToTruncate(Path file) {
        try {
            return Files.size(file) == 0L;
        } catch (NoSuchFileException e) {
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
