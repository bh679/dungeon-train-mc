package games.brennan.dungeontrain.util;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AtomicTextFileTest {

    @TempDir
    Path dir;

    @Test
    void makesTheFolderReplacesWholeAndLeavesNothingBeside() throws Exception {
        Path file = dir.resolve("new/folder/a.json");
        AtomicTextFile.write(file, "a longer first version");
        AtomicTextFile.write(file, "é");
        assertEquals("é", Files.readString(file));
        try (Stream<Path> left = Files.list(file.getParent())) {
            assertEquals(List.of(file), left.toList());
        }
    }
}
