package games.brennan.dungeontrain.editor;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An undo must not write over a config file that has moved on since its step. The case that lost
 * work: undoing "Created longerplatform from longplatform" deleted the copy's variant sidecar —
 * which the step had created with 16 entries and the author had since grown to 96.
 */
final class EditorEditHistoryFileStaleTest {

    private static final String SIDECAR = "pillars/adjunct_stairs_platform/longerplatform.variants.json";

    private static EditorEditHistory.Step step(EditorEditHistory.FileSnapshot... files) {
        return new EditorEditHistory.Step("plot", "editor tracks", List.of(), List.of(), List.of(files));
    }

    private static void write(Path root, String rel, String text) throws IOException {
        Path f = root.resolve(rel);
        Files.createDirectories(f.getParent());
        Files.writeString(f, text, StandardCharsets.UTF_8);
    }

    private static Function<String, String> reader(Path root) {
        return rel -> EditorConfigDiff.read(root, rel);
    }

    @Test
    @DisplayName("A file still as the step left it: not stale, the undo may go ahead")
    void unchangedIsNotStale(@TempDir Path root) throws IOException {
        write(root, SIDECAR, "{\"v\":16}");
        EditorEditHistory.Step s = step(new EditorEditHistory.FileSnapshot(SIDECAR, null, "{\"v\":16}"));
        assertFalse(s.isStale(pos -> null, reader(root)));
    }

    @Test
    @DisplayName("A file the step created and the author edited since: stale, so it is not deleted")
    void createdThenEditedIsStale(@TempDir Path root) throws IOException {
        write(root, SIDECAR, "{\"v\":96}");
        EditorEditHistory.Step s = step(new EditorEditHistory.FileSnapshot(SIDECAR, null, "{\"v\":16}"));
        assertTrue(s.isStale(pos -> null, reader(root)));
    }

    @Test
    @DisplayName("A file the step edited and that moved on again: stale")
    void editedSinceIsStale(@TempDir Path root) throws IOException {
        write(root, "weights.json", "{\"a\":3}");
        EditorEditHistory.Step s = step(new EditorEditHistory.FileSnapshot("weights.json", "{\"a\":1}", "{\"a\":2}"));
        assertTrue(s.isStale(pos -> null, reader(root)));
    }

    @Test
    @DisplayName("A file the step deleted that exists again: stale")
    void deletedThenRecreatedIsStale(@TempDir Path root) throws IOException {
        write(root, "stages.json", "{}");
        EditorEditHistory.Step s = step(new EditorEditHistory.FileSnapshot("stages.json", "{\"old\":1}", null));
        assertTrue(s.isStale(pos -> null, reader(root)));
    }

    @Test
    @DisplayName("A file the step deleted that is still gone: not stale")
    void deletedAndStillGoneIsNotStale(@TempDir Path root) {
        EditorEditHistory.Step s = step(new EditorEditHistory.FileSnapshot("stages.json", "{\"old\":1}", null));
        assertFalse(s.isStale(pos -> null, reader(root)));
    }

    @Test
    @DisplayName("Redo checks the same way: the inverted step expects what the undo left")
    void redoChecksInverse(@TempDir Path root) throws IOException {
        EditorEditHistory.Step undone = step(new EditorEditHistory.FileSnapshot(SIDECAR, null, "{\"v\":16}"))
            .inverted();
        // After the undo the file was gone; recreated since, a redo must not overwrite it.
        assertFalse(undone.isStale(pos -> null, reader(root)));
        write(root, SIDECAR, "{\"v\":1}");
        assertTrue(undone.isStale(pos -> null, reader(root)));
    }

    @Test
    @DisplayName("read: text when present, null when absent")
    void read(@TempDir Path root) throws IOException {
        assertNull(EditorConfigDiff.read(root, "nope.json"));
        write(root, "a/b.json", "x");
        assertEquals("x", EditorConfigDiff.read(root, "a/b.json"));
    }
}
