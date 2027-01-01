package games.brennan.dungeontrain.vault;

import games.brennan.dungeontrain.data.InstallKey;
import games.brennan.dungeontrain.data.SealedJson;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link VaultState}: the numbers the relay gave this computer, kept between sessions. */
final class VaultStateTest {

    @TempDir Path keyDir;
    @TempDir Path stateDir;
    private final UUID player = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        InstallKey.useDirectoryForTests(keyDir);
        VaultState.useDirectoryForTests(stateDir);
    }

    @AfterEach
    void tearDown() {
        VaultState.resetForTests();
        InstallKey.resetForTests();
    }

    @Test
    @DisplayName("no number is known before the file is read, or for a vault never numbered")
    void nothingKnownAtFirst() {
        assertNull(VaultState.known(player, "hard"));
        VaultState.load(player);
        assertNull(VaultState.known(player, "hard"));
    }

    @Test
    @DisplayName("a number is kept per difficulty and read back in a new session")
    void keptBetweenSessions() {
        VaultState.set(player, "hard", 7);
        VaultState.set(player, "easy", 2);
        VaultState.set(player, "hard", 8);
        assertEquals(8L, VaultState.known(player, "hard"));
        VaultState.useDirectoryForTests(stateDir); // a new session: nothing in memory
        assertNull(VaultState.known(player, "hard"));
        VaultState.load(player);
        assertEquals(8L, VaultState.known(player, "hard"));
        assertEquals(2L, VaultState.known(player, "easy"));
    }

    @Test
    @DisplayName("a hand-edited file, or another player's, reads as no number at all")
    void editedFileIsIgnored() throws Exception {
        VaultState.set(player, "hard", 7);
        Path file = stateDir.resolve(player + ".json");
        Files.writeString(file, Files.readString(file).replace("\"hard\":7", "\"hard\":99"));
        VaultState.useDirectoryForTests(stateDir);
        VaultState.load(player);
        assertNull(VaultState.known(player, "hard"));

        UUID other = UUID.randomUUID();
        String theirs = VaultState.text(Map.of("hard", 5L), SealedJson.scope("vault-state", other, "all"));
        assertTrue(VaultState.parse(theirs, SealedJson.scope("vault-state", player, "all")).isEmpty());
        assertEquals(Map.of("hard", 5L), VaultState.parse(theirs, SealedJson.scope("vault-state", other, "all")));
    }

    @Test
    @DisplayName("a bad difficulty or a negative number is never kept")
    void badValuesAreRefused() {
        VaultState.set(player, "Hard!", 3);
        VaultState.set(player, "hard", -1);
        assertNull(VaultState.known(player, "hard"));
        assertNull(VaultState.known(player, "Hard!"));
    }
}
