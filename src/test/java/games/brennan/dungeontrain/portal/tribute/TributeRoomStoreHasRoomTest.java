package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whether a player has a room saved for a kind of run: what the main menu's tribute room button is shown on. */
class TributeRoomStoreHasRoomTest {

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

    private static void put(Path at, String difficulty) throws IOException {
        net.minecraft.nbt.NbtIo.writeCompressed(new TributeRoomBlob(ID, "Ash", new CompoundTag(), 1, 1L, difficulty).encode(), at);
    }

    @Test
    @DisplayName("no file is no room")
    void none() {
        assertFalse(TributeRoomStore.hasRoom(file, legacy, "hard"));
    }

    @Test
    @DisplayName("the keyed file is a room, without being read")
    void keyed() throws IOException {
        Files.writeString(file, "not a room file");
        assertTrue(TributeRoomStore.hasRoom(file, legacy, "hard"));
    }

    @Test
    @DisplayName("a room saved for another difficulty is not this one's")
    void otherDifficulty() throws IOException {
        put(dir.resolve(ID + ".easy.nbt"), "easy");
        assertFalse(TributeRoomStore.hasRoom(file, legacy, "hard"));
    }

    @Test
    @DisplayName("a room from before rooms were keyed counts under its own difficulty only")
    void unkeyed() throws IOException {
        put(legacy, "easy");
        assertFalse(TributeRoomStore.hasRoom(file, legacy, "hard"));
        put(legacy, "hard");
        assertTrue(TributeRoomStore.hasRoom(file, legacy, "hard"));
    }
}
