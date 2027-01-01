package games.brennan.dungeontrain.vault;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.data.InstallKey;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link VaultWatch}: the field a backup carries for the relay's vault, and the number read from its answer. */
final class VaultWatchTest {

    private static final String TAG = "0123456789abcdef0123456789abcdef";
    private static final VaultWatch.Keys KEYS = new VaultWatch.Keys("survival|hard", "hard", "hard", "hard");

    @TempDir Path keyDir;
    @TempDir Path stateDir;
    private final UUID player = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");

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
    @DisplayName("the field names the computer, the vault's chests, the number it started from and the world")
    void fieldIsWhole() {
        JsonObject f = VaultWatch.field(TAG, "hard", KEYS, 4L, "abc123", 17, false);
        assertEquals(TAG, f.get("tag").getAsString());
        assertEquals("hard", f.get("difficulty").getAsString());
        assertEquals("survival|hard", f.getAsJsonObject("keys").get("ender").getAsString());
        assertEquals("hard", f.getAsJsonObject("keys").get("perks").getAsString());
        assertEquals(4, f.get("base").getAsLong());
        assertEquals(17, f.getAsJsonObject("world").get("counter").getAsLong());
        assertFalse(f.has("release"));
    }

    @Test
    @DisplayName("a computer with no number yet, and a world with no market, say nothing of either")
    void unknownsAreLeftOut() {
        JsonObject f = VaultWatch.field(TAG, "hard", KEYS, null, null, -1, true);
        assertFalse(f.has("base"));
        assertFalse(f.has("world"));
        assertTrue(f.get("release").getAsBoolean());
    }

    @Test
    @DisplayName("only leaving hands the vault back")
    void onlyLeavingReleases() {
        assertTrue(VaultWatch.releases("logout"));
        assertTrue(VaultWatch.releases("server_stop"));
        assertFalse(VaultWatch.releases("echest_change"));
        assertFalse(VaultWatch.releases("chest_change"));
        assertFalse(VaultWatch.releases("progress_change"));
    }

    @Test
    @DisplayName("the relay's number for a backup's vault is remembered")
    void answerIsRemembered() {
        String sent = "{\"v\":1,\"uuid\":\"7b7774bd61fc44b59b8b3f38ce70a443\",\"vault\":{\"tag\":\"" + TAG + "\"}}";
        VaultWatch.answered(sent, "{\"ok\":true,\"id\":\"b_1\",\"duplicate\":false,\"proven\":true,\"vault\":{\"difficulty\":\"hard\",\"seq\":6}}");
        assertEquals(6L, VaultState.known(player, "hard"));
    }

    @Test
    @DisplayName("an answer with no vault, an older relay's, or one for a backup that had none changes nothing")
    void otherAnswersAreIgnored() {
        String sent = "{\"v\":1,\"uuid\":\"7b7774bd61fc44b59b8b3f38ce70a443\",\"vault\":{\"tag\":\"" + TAG + "\"}}";
        VaultWatch.answered(sent, "{\"ok\":true,\"id\":\"b_1\",\"duplicate\":false,\"proven\":false}");
        VaultWatch.answered(sent, "");
        VaultWatch.answered(sent, "not json");
        VaultWatch.answered("{\"v\":1,\"uuid\":\"7b7774bd61fc44b59b8b3f38ce70a443\"}", "{\"ok\":true,\"vault\":{\"difficulty\":\"hard\",\"seq\":6}}");
        assertNull(VaultState.known(player, "hard"));
    }
}
