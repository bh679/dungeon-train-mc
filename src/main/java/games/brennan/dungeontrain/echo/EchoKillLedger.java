package games.brennan.dungeontrain.echo;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * How often players have killed each local echo on this install ({@link LocalEchoDrops}): one echo key
 * per kill, one per line, in {@code <gameDir>/dungeontrain/stats/echo-kills.txt}. A world that plays
 * apart (perks test, Server Test) has a file of its own. Server thread only.
 */
final class EchoKillLedger {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{32}");

    private final Path file;
    private Map<String, Integer> kills;

    EchoKillLedger(Path file) {
        this.file = file;
    }

    /** The install's ledger for save profile {@code apart}, null for live play. */
    static EchoKillLedger ofInstall(String apart) {
        return new EchoKillLedger(PlayerDataPaths.dir(PlayerDataPaths.STATS).resolve(fileName(apart)));
    }

    static String fileName(String apart) {
        return apart == null ? "echo-kills.txt" : "echo-kills-" + apart + ".txt";
    }

    int kills(String key) {
        return all().getOrDefault(key, 0);
    }

    /** Counts one more kill of {@code key}. Remembered this session even if the write fails. */
    void addKill(String key) {
        all().merge(key, 1, Integer::sum);
        try {
            Files.createDirectories(file.getParent());
            // Newline first too: a line cut short by a crash can't swallow this one.
            Files.writeString(file, "\n" + key + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] could not save an echo kill to {}: {}", file, e.toString());
        }
    }

    private Map<String, Integer> all() {
        if (kills == null) kills = read();
        return kills;
    }

    private Map<String, Integer> read() {
        Map<String, Integer> out = new HashMap<>();
        if (!Files.isRegularFile(file)) return out;
        try (Stream<String> lines = Files.lines(file)) {
            lines.map(String::trim).filter(l -> KEY.matcher(l).matches()).forEach(l -> out.merge(l, 1, Integer::sum));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] could not read echo kills from {}: {}", file, e.toString());
        }
        return out;
    }
}
