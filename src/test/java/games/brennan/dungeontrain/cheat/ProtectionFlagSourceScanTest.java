package games.brennan.dungeontrain.cheat;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * DT never turns the vanilla "can't be hurt" flags on for a player. Both are saved with the
 * character, so a window that sets one and misses a way out (a quit, a crash) hands a live run
 * lasting immunity. Protection while DT moves a player goes through {@link ProtectionHolds}, which
 * lives in memory only.
 *
 * <p>Allowed: {@code FrozenMobs} (editor mobs, never players), {@link ProtectionFlagWatch} (only
 * ever clears), {@link ProtectionHolds} and {@code TributeRoomGuard} (both set the NeoForge check
 * event's answer, not the flag; the guard only for a tribute room's decor, never a player).</p>
 */
final class ProtectionFlagSourceScanTest {

    private static final Set<String> ALLOWED_FILES =
        Set.of("FrozenMobs.java", "ProtectionFlagWatch.java", "ProtectionHolds.java", "TributeRoomGuard.java");

    private static final Pattern SET_FLAG = Pattern.compile("\\.setInvulnerable\\(");
    private static final Pattern ABILITIES_ON = Pattern.compile("\\.invulnerable\\s*=\\s*(?!=)");
    private static final Pattern BLOCK_COMMENT = Pattern.compile("/\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern LINE_COMMENT = Pattern.compile("//[^\\n]*");

    @Test
    void noPlayerProtectionFlagIsSetOutsideTheAllowedFiles() throws IOException {
        Path root = RepoPaths.root().resolve("src/main/java");
        List<String> offenders = new ArrayList<>();
        int scanned = 0;
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : (Iterable<Path>) files.filter(p -> p.toString().endsWith(".java"))::iterator) {
                scanned++;
                if (ALLOWED_FILES.contains(file.getFileName().toString())) continue;
                String source = stripComments(Files.readString(file));
                for (Pattern pattern : List.of(SET_FLAG, ABILITIES_ON)) {
                    Matcher m = pattern.matcher(source);
                    while (m.find()) {
                        int line = 1 + (int) source.substring(0, m.start()).chars().filter(c -> c == '\n').count();
                        offenders.add(root.relativize(file) + ":" + line);
                    }
                }
            }
        }
        assertTrue(scanned > 100, "Scanner read only " + scanned + " files: is it broken?");
        assertTrue(offenders.isEmpty(), () -> "Use ProtectionHolds instead of the saved vanilla flag. Offenders:\n  "
            + String.join("\n  ", offenders));
    }

    private static String stripComments(String source) {
        String noBlock = BLOCK_COMMENT.matcher(source).replaceAll(r -> r.group().replaceAll("[^\\n]", " "));
        return LINE_COMMENT.matcher(noBlock).replaceAll("");
    }
}
