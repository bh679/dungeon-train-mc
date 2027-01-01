package games.brennan.dungeontrain.client.respawn;

import games.brennan.dungeontrain.player.ImmediateRespawnMode;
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

final class NewWorldRespawnUnlockTest {

    private static final String ME = "0123456789abcdef0123456789abcdef";
    private static final String OTHER = "fedcba9876543210fedcba9876543210";

    @TempDir Path dir;

    @Test
    @DisplayName("New world is offered last, and only once unlocked")
    void choices() {
        assertEquals(List.of(ImmediateRespawnMode.OFF, ImmediateRespawnMode.TRIBUTE_ROOM),
            NewWorldRespawnUnlock.choices(false));
        assertEquals(List.of(ImmediateRespawnMode.OFF, ImmediateRespawnMode.TRIBUTE_ROOM, ImmediateRespawnMode.NEW_WORLD),
            NewWorldRespawnUnlock.choices(true));
    }

    @Test
    @DisplayName("no folder, an empty one, or only someone else's room: no visit")
    void noRoomOfTheirOwn() throws IOException {
        assertFalse(NewWorldRespawnUnlock.hasOwnRoom(dir.resolve("missing"), ME));
        assertFalse(NewWorldRespawnUnlock.hasOwnRoom(dir, ME));
        Files.writeString(dir.resolve(OTHER + ".hard.nbt"), "");
        assertFalse(NewWorldRespawnUnlock.hasOwnRoom(dir, ME));
    }

    @Test
    @DisplayName("their own saved room counts, whatever its difficulty, and in the older file name")
    void ownRoom() throws IOException {
        Path keyed = Files.writeString(dir.resolve(ME + ".hard.nbt"), "");
        assertTrue(NewWorldRespawnUnlock.hasOwnRoom(dir, ME));
        Files.delete(keyed);
        Files.writeString(dir.resolve(ME + ".nbt"), "");
        assertTrue(NewWorldRespawnUnlock.hasOwnRoom(dir, ME));
    }
}
