package games.brennan.dungeontrain.editor;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The source-tree copy of a plot's loot follows the plot: written while there is loot, gone once
 * there is none. A cleared portal room used to leave its old loot behind in the source tree, where
 * it could be committed and shipped.
 */
final class ContainerContentsSourceSyncTest {

    private static final String KEY = "track:portal_room:synctest";
    private static final String BASENAME = ContainerContentsStore.basenameFor(KEY);
    private static final BlockPos POOLED = new BlockPos(1, 2, 3);
    private static final BlockPos LINKED = new BlockPos(4, 5, 6);
    private static final String WITH_LOOT = """
        {"schemaVersion": 3,
         "pools": {"1,2,3": {"entries": [{"id": "minecraft:diamond", "count": 3, "weight": 5}]}},
         "links": {"4,5,6": "some_prefab"}}
        """;

    @TempDir Path checkout;
    private Path source;
    private Path classpathTwin;
    private Path config;

    @BeforeEach
    void layout() {
        source = checkout.resolve("src/main/resources/data/dungeontrain/containers").resolve(BASENAME);
        classpathTwin = checkout.resolve("build/resources/main/data/dungeontrain/containers").resolve(BASENAME);
        config = checkout.resolve("run/user/containers").resolve(BASENAME);
    }

    private static Path write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        return Files.writeString(file, text);
    }

    @Test
    @DisplayName("clearing every pool and link deletes the source copy and its classpath twin")
    void clearedStoreDeletesSource() throws IOException {
        ContainerContentsStore store = ContainerContentsStore.fromJsonText(KEY, WITH_LOOT);
        store.writeSourceFile(source);
        assertTrue(Files.readString(source).contains("minecraft:diamond"));
        assertTrue(Files.readString(source).contains("some_prefab"));
        write(classpathTwin, WITH_LOOT);

        for (BlockPos pos : List.copyOf(store.allPositions())) store.removePool(pos);
        store.writeSourceFile(source);

        assertFalse(Files.exists(source), "stale loot must not stay in the source tree");
        assertFalse(Files.exists(classpathTwin), "nor be served from the dev classpath");
    }

    @Test
    @DisplayName("a store that still has only a pool, or only a link, is written")
    void partlyClearedStoreIsWritten() throws IOException {
        ContainerContentsStore linkOnly = ContainerContentsStore.fromJsonText(KEY, WITH_LOOT);
        linkOnly.removePool(POOLED);
        linkOnly.writeSourceFile(source);
        assertFalse(Files.readString(source).contains("minecraft:diamond"));
        assertTrue(Files.readString(source).contains("some_prefab"));

        ContainerContentsStore poolOnly = ContainerContentsStore.fromJsonText(KEY, WITH_LOOT);
        poolOnly.removePool(LINKED);
        poolOnly.writeSourceFile(source);
        assertTrue(Files.readString(source).contains("minecraft:diamond"));
        assertFalse(Files.readString(source).contains("some_prefab"));
    }

    @Test
    @DisplayName("a plot that never had loot gains no source file from a save or a promote")
    void neverAuthoredGainsNoFile() throws IOException {
        ContainerContentsStore empty = ContainerContentsStore.detached(KEY);
        empty.writeSourceFile(source);
        assertFalse(Files.exists(source));

        write(config, empty.asJsonText());
        assertFalse(ContainerContentsStore.promoteFile(KEY, config, source));
        assertFalse(Files.exists(source));
    }

    @Test
    @DisplayName("promoting an emptied config copy deletes the old source copy")
    void promoteOfEmptiedConfigDeletesSource() throws IOException {
        write(config, ContainerContentsStore.detached(KEY).asJsonText());
        write(source, WITH_LOOT);

        assertFalse(ContainerContentsStore.promoteFile(KEY, config, source));
        assertFalse(Files.exists(source));
    }

    @Test
    @DisplayName("promoting a config copy with loot, or one that cannot be read, copies it verbatim")
    void promoteCopiesVerbatim() throws IOException {
        for (String text : List.of(WITH_LOOT, "{\"pools\": {", "")) {
            write(config, text);
            assertTrue(ContainerContentsStore.promoteFile(KEY, config, source));
            assertEquals(text, Files.readString(source));
        }
    }
}
