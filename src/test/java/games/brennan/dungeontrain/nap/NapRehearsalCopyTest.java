package games.brennan.dungeontrain.nap;

import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;

import static games.brennan.dungeontrain.nap.NapTestFiles.napAt;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapStore#copyToTest}: Test gets a nap of its own and the live one still waits. */
final class NapRehearsalCopyTest {

    private static final String LIVE = NapSlot.key(false, Difficulty.HARD);
    private static final String TEST = "survival-perktest";

    @TempDir Path root;
    private NapStore store;
    private final UUID player = UUID.randomUUID();

    @BeforeEach
    void setUp() throws IOException {
        Path dir = Files.createDirectories(root.resolve("dungeontrain"));
        InstallKey.useDirectoryForTests(dir);
        store = new NapStore(dir);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    @Test
    @DisplayName("the copy wakes only in Test, and using it up leaves the live nap waiting, byte for byte")
    void copy() throws IOException {
        NapSnapshot live = napAt("World 1", 10L);
        store.save(player, LIVE, live);
        byte[] before = Files.readAllBytes(store.fileFor(player, LIVE));

        NapSnapshot copy = store.copyToTest(player, LIVE).orElseThrow();
        assertNotEquals(live.napId(), copy.napId());
        assertNotEquals("World 1", copy.levelId(), "never names a real save folder");
        assertFalse(copy.levelId().isEmpty());
        assertTrue(NapSlot.matches(TEST, copy));
        assertFalse(NapSlot.matches(LIVE, copy));
        assertEquals(copy.napId(), store.load(player, TEST).orElseThrow().napId());

        NapSnapshot bound = store.bind(player, TEST, copy, "Perks Test 1");
        store.consume(player, TEST, bound);
        assertTrue(store.load(player, TEST).isEmpty());
        assertEquals(live, store.load(player, LIVE).orElseThrow());
        assertArrayEquals(before, Files.readAllBytes(store.fileFor(player, LIVE)));
    }

    @Test
    @DisplayName("a nap half way through waking is copied unbound")
    void boundNap() throws IOException {
        store.save(player, LIVE, napAt("World 1", 10L).boundTo("World 2"));
        assertFalse(store.copyToTest(player, LIVE).orElseThrow().bound());
        assertTrue(store.load(player, LIVE).orElseThrow().bound());
    }

    @Test
    @DisplayName("with no live nap, Test's own leftover goes too")
    void noLiveNap() throws IOException {
        store.save(player, LIVE, napAt("World 1", 10L));
        store.copyToTest(player, LIVE);
        store.consume(player, LIVE, store.load(player, LIVE).orElseThrow());
        assertEquals(Optional.empty(), store.copyToTest(player, LIVE));
        assertFalse(store.hasFile(player, TEST));
    }

    @Test
    @DisplayName("a live nap that can't be vouched for is refused and left alone")
    void damagedNap() throws IOException {
        store.save(player, LIVE, napAt("World 1", 10L));
        NapSnapshot other = napAt("World 9", 99L);
        NapTestFiles.writeUnmarked(store, player, LIVE, other);
        byte[] before = Files.readAllBytes(store.fileFor(player, LIVE));
        assertThrows(IOException.class, () -> store.copyToTest(player, LIVE));
        assertArrayEquals(before, Files.readAllBytes(store.fileFor(player, LIVE)));
        assertFalse(store.hasFile(player, TEST));
    }
}
