package games.brennan.dungeontrain.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeontrain.RepoPaths;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Every gate that picks a save profile or decides what may leave the world asks
 * {@link OffRecordWorld}, never the perks test flag directly: a gate that asked the flag would let a
 * Server Test world read and write live profiles. The files below are the only ones allowed to ask
 * the flag, each for something that is about perks testing itself.
 */
class OffRecordWorldCallersTest {

    private static final Path MAIN = RepoPaths.root().resolve("src/main/java/games/brennan/dungeontrain");

    private static final String DIRECT = "PerksGate.isTestWorld()";

    /** Path under {@link #MAIN}, and why it may ask. */
    private static final Set<String> ALLOWED = Set.of(
        "cheat/OffRecordWorld.java",              // the one place both modes are joined
        "cheat/RunIntegrity.java",                // the Test badge, which is the perks test's own
        "event/CheatDetectionEvents.java",        // the Test badge and its "perks are on" line
        "compat/EnderChestLockBridge.java",       // the "Test" chest title
        "command/NarrativeCommand.java",          // perk welcome book progress, kept per perks test
        "event/PerkWelcomeBookEvents.java");      // the same

    @Test
    @DisplayName("no gate asks the perks test flag directly")
    void gatesAskOffRecordWorld() throws IOException {
        assertTrue(Files.isDirectory(MAIN), "run from the project root: " + MAIN.toAbsolutePath());
        List<String> stray;
        try (Stream<Path> files = Files.walk(MAIN)) {
            stray = files.filter(p -> p.toString().endsWith(".java"))
                .filter(OffRecordWorldCallersTest::asksDirectly)
                .map(p -> MAIN.relativize(p).toString().replace('\\', '/'))
                .filter(p -> !ALLOWED.contains(p))
                .sorted().toList();
        }
        assertEquals(List.of(), stray, "ask OffRecordWorld.isApart() or profile() instead of " + DIRECT);
    }

    private static boolean asksDirectly(Path file) {
        try {
            return Files.readString(file).contains(DIRECT);
        } catch (IOException e) {
            throw new IllegalStateException("could not read " + file, e);
        }
    }
}
