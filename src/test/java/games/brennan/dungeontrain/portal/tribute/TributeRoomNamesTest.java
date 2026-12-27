package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The name a room was last saved under, without reading the room for it. */
class TributeRoomNamesTest {

    private static final String ID = "7b7774bd61fc44b59b8b3f38ce70a443";

    @TempDir
    Path dir;
    private Path file;
    private Path legacy;

    @BeforeEach
    void setUp() {
        file = dir.resolve(ID + ".hard.nbt");
        legacy = dir.resolve(ID + ".nbt");
    }

    private static TributeRoomBlob room(String name, String difficulty) {
        return new TributeRoomBlob(ID, name, new CompoundTag(), 1, 1L, difficulty);
    }

    private Optional<String> name() {
        return TributeRoomStore.ownerName(file, legacy, "hard");
    }

    /** A room on disk this game has neither written nor read. */
    private static void put(Path at, TributeRoomBlob room) throws IOException {
        net.minecraft.nbt.NbtIo.writeCompressed(room.encode(), at);
    }

    @Test
    @DisplayName("once the room was read its name needs no file")
    void readOnce() throws IOException {
        put(file, room("Ash", "hard"));
        assertEquals("Ash", TributeRoomStore.loadByOwner(file, legacy, "hard").orElseThrow().ownerName());
        Files.delete(file);
        assertEquals(Optional.of("Ash"), name());
    }

    @Test
    @DisplayName("a room not read yet is read for its name, once")
    void notReadYet() throws IOException {
        put(file, room("Ash", "hard"));
        assertEquals(Optional.of("Ash"), name());
        Files.delete(file);
        assertEquals(Optional.of("Ash"), name());
    }

    @Test
    @DisplayName("a save under a new name is the name; one that failed is not")
    void saved() throws IOException {
        assertTrue(TributeRoomStore.write(file, room("Ash", "hard")));
        assertTrue(TributeRoomStore.write(file, room("Birch", "hard")));
        assertEquals(Optional.of("Birch"), name());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.createDirectories(tmp);
        assertFalse(TributeRoomStore.write(file, room("Cedar", "hard")));
        assertEquals(Optional.of("Birch"), name());
    }

    @Test
    @DisplayName("a save still waiting to be written already counts, as it does for a read of the room")
    void queued() throws Exception {
        assertTrue(TributeRoomStore.write(file, room("Ash", "hard")));
        CountDownLatch busy = new CountDownLatch(1);
        CompletableFuture<Void> hold = TributeRoomStore.runIo(() -> {
            try {
                busy.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        CompletableFuture<Boolean> save;
        try {
            save = TributeRoomStore.saveAsync(file, room("Birch", "hard"));
            assertEquals(Optional.of("Birch"), name());
        } finally {
            busy.countDown();
        }
        assertTrue(save.get(10, TimeUnit.SECONDS));
        hold.get(10, TimeUnit.SECONDS);
        assertEquals(Optional.of("Birch"), name());
    }

    @Test
    @DisplayName("a room from before rooms were keyed gives its name under its own difficulty only")
    void unkeyed() throws IOException {
        put(legacy, room("Ash", "easy"));
        assertEquals(Optional.empty(), name());
        put(legacy, room("Ash", "hard"));
        assertEquals(Optional.of("Ash"), name());
    }

    @Test
    @DisplayName("no room has no name, and that is not remembered")
    void none() {
        assertEquals(Optional.empty(), name());
        assertTrue(TributeRoomStore.write(file, room("Ash", "hard")));
        assertEquals(Optional.of("Ash"), name());
    }
}
