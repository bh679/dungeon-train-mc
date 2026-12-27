package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.RepoPaths;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A room file is written through {@link TributeRoomWrites}, which first saves a room that is still waiting to be.
 * A new writer that calls the store itself fails here: give {@link TributeRoomWrites} a method for it instead.
 */
final class TributeRoomWritesScanTest {

    private static final Pattern WRITE = Pattern.compile(
        "TributeRoomStore(\\.|::)(write|writeFirst|writeAndTell|saveAsync|saveOnIo|saveOver)\\b");
    private static final Pattern COMMENT = Pattern.compile("/\\*.*?\\*/|//[^\\n]*", Pattern.DOTALL);

    @Test
    @DisplayName("only the one way in, and the waiting room itself, write a room file")
    void nothingElseWritesARoomFile() throws IOException {
        Path root = RepoPaths.root().resolve("src/main/java");
        Set<String> writers = new TreeSet<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String code = COMMENT.matcher(Files.readString(file)).replaceAll("");
                if (WRITE.matcher(code).find()) writers.add(file.getFileName().toString());
            }
        }
        writers.remove("TributeRoomStore.java");   // its own overloads
        assertEquals(Set.of("TributeRoomWrites.java", "TributeVisitWaitingRoom.java"), writers);
    }
}
