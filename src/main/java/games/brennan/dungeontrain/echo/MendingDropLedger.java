package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Echoes this install already knows have dropped their Mending ({@link EchoMending}), one key per line
 * in {@code <gameDir>/dungeontrain/stats/echo-mending.txt}. It saves asking the relay twice, and it is
 * the whole answer for a player who declined internet features. Server thread only.
 */
final class MendingDropLedger {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String FILE_NAME = "echo-mending.txt";
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{32}");

    private final Path file;
    private Set<String> used;

    MendingDropLedger(Path file) {
        this.file = file;
    }

    static MendingDropLedger ofInstall() {
        return new MendingDropLedger(PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(FILE_NAME));
    }

    boolean isUsed(String key) {
        return used().contains(key);
    }

    /** Records {@code key}; true when it was not there before. Remembered this session even if the write fails. */
    boolean markUsed(String key) {
        if (!used().add(key)) return false;
        try {
            Files.createDirectories(file.getParent());
            // Newline first too: a line cut short by a crash can't swallow this one.
            Files.writeString(file, "\n" + key + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] could not save a used echo to {}: {}", file, e.toString());
        }
        return true;
    }

    private Set<String> used() {
        if (used == null) used = read();
        return used;
    }

    private Set<String> read() {
        if (!Files.isRegularFile(file)) return new HashSet<>();
        try (Stream<String> lines = Files.lines(file)) {
            Set<String> out = new HashSet<>();
            lines.map(String::trim).filter(l -> KEY.matcher(l).matches()).forEach(out::add);
            return out;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not read used echoes from {}: {}", file, e.toString());
            return new HashSet<>();
        }
    }
}
