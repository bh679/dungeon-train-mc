package games.brennan.dungeontrain.client.snapshot;

import net.minecraft.resources.ResourceLocation;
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

/** Setting a crashed run's photos aside for the same run ({@link NapRideSnapshots#setAside}). */
class CrashedRidePhotosTest {

    private static final String WORLD = "World 1798051791196";

    @TempDir
    Path game;

    private Path run() {
        return game.resolve("ride-snapshots");
    }

    private Path kept() {
        return game.resolve("nap-ride-snapshots");
    }

    private void photo(Path dir, String levelId, String name) throws IOException {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve(name), levelId);
        RideSnapshot shot = new RideSnapshot(ResourceLocation.parse("test:a"), SnapshotTag.SCENIC, 640, 360, 1L);
        assertTrue(RideSnapshotDisk.writeIndex(dir,
                NapRideIndex.toJson(levelId, List.of(NapRideIndex.Entry.of(name, shot)))));
    }

    @Test
    @DisplayName("the crashed run's photos move to its own folder")
    void movesTheRun() throws IOException {
        photo(run(), WORLD, "ride-7.png");
        assertTrue(NapRideSnapshots.setAside(run(), kept(), WORLD));
        assertFalse(Files.exists(run()));
        assertTrue(Files.isRegularFile(kept().resolve(WORLD).resolve("ride-7.png")));
        assertEquals(1, NapRideIndex.fromJson(Files.readString(kept().resolve(WORLD).resolve(NapRideIndex.FILE))).size());
    }

    @Test
    @DisplayName("photos of another world, or without a list, stay to be wiped")
    void leavesOthers() throws IOException {
        photo(run(), "World 1", "ride-1.png");
        assertFalse(NapRideSnapshots.setAside(run(), kept(), WORLD));
        Files.delete(run().resolve(NapRideIndex.FILE));
        assertFalse(NapRideSnapshots.setAside(run(), kept(), "World 1"));
        assertFalse(NapRideSnapshots.setAside(game.resolve("missing"), kept(), WORLD));
        assertFalse(NapRideSnapshots.setAside(run(), kept(), "../escape"));
        assertFalse(Files.exists(kept()));
    }

    @Test
    @DisplayName("a second crash before the photos were restored keeps the first ones")
    void keepsUnrestored() throws IOException {
        photo(kept().resolve(WORLD), WORLD, "ride-1.png");
        Files.createDirectories(run());
        assertFalse(NapRideSnapshots.setAside(run(), kept(), WORLD));
        assertTrue(Files.isRegularFile(kept().resolve(WORLD).resolve("ride-1.png")));
    }

    @Test
    @DisplayName("a second crash after they were restored keeps the newer list")
    void replacesRestored() throws IOException {
        photo(kept().resolve(WORLD), WORLD, "ride-1.png");
        photo(run(), WORLD, "ride-2.png");
        assertTrue(NapRideSnapshots.setAside(run(), kept(), WORLD));
        assertFalse(Files.exists(kept().resolve(WORLD).resolve("ride-1.png")));
        assertTrue(Files.isRegularFile(kept().resolve(WORLD).resolve("ride-2.png")));
    }

    @Test
    @DisplayName("only the crashed run gets them back, and joining another world first ends the offer")
    void onlyTheCrashedRun() {
        NapRideSnapshots.keepCrashed(WORLD);
        assertTrue(NapRideSnapshots.takeCrashed(WORLD));
        assertFalse(NapRideSnapshots.takeCrashed(WORLD));
        NapRideSnapshots.keepCrashed(WORLD);
        assertFalse(NapRideSnapshots.takeCrashed("World 2"));
        assertFalse(NapRideSnapshots.takeCrashed(WORLD));
        NapRideSnapshots.keepCrashed(WORLD);
        assertFalse(NapRideSnapshots.takeCrashed(null));
        assertFalse(NapRideSnapshots.takeCrashed(WORLD));
    }
}
