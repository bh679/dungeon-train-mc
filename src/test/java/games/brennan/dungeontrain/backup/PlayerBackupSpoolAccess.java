package games.brennan.dungeontrain.backup;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import java.util.function.UnaryOperator;

/** Lets tests in other packages drive a {@link PlayerBackupSpool} over a folder of their own. */
public final class PlayerBackupSpoolAccess {

    private final Path dir;
    private final PlayerBackupSpool spool;

    public PlayerBackupSpoolAccess(Path dir, ToIntFunction<String> relay, Predicate<String> mayGo) {
        this.dir = dir;
        this.spool = new PlayerBackupSpool(() -> dir, relay::applyAsInt, UnaryOperator.identity(), "Test", mayGo);
    }

    public PlayerBackupSpool spool() {
        return spool;
    }

    /** Wait for what was submitted, and for the send it started. */
    public void awaitStores() {
        spool.awaitStores(Duration.ofSeconds(5));
        spool.awaitSends(Duration.ofSeconds(5));
    }

    public int drainNow() {
        return spool.drainNow();
    }

    public long waiting() {
        try (var files = Files.list(dir)) {
            return files.filter(f -> f.toString().endsWith(PlayerBackupSpool.SUFFIX)).count();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
