package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** A perks tester's live runs having perks before the launch. */
final class EarlyPerksTest {

    private static final UUID TESTER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @TempDir Path dir;
    private Path file;

    @BeforeEach
    void setUp() {
        file = dir.resolve("config").resolve(EarlyPerks.FILE_NAME);
        reset();
    }

    @AfterEach
    void reset() {
        EarlyPerks.resetForTests();
        PerksLiveAnswer.resetForTests(false);
        PerksLaunch.unlatch();
        PerksLaunch.setInRemoteWorld(false);
        PerksGate.clearClient();
        System.clearProperty(PerksLiveAnswer.DEV_OVERRIDE_PROPERTY);
    }

    @Test
    @DisplayName("the armed world starts perks for its owner, and every later world keeps them, after a restart too")
    void staysOn() {
        assertFalse(EarlyPerks.onWorldStart("World 1", TESTER, file));
        EarlyPerks.arm("World 2");
        assertTrue(EarlyPerks.onWorldStart("World 2", TESTER, file));
        assertTrue(EarlyPerks.onWorldStart("World 3", TESTER, file));
        EarlyPerks.resetForTests();
        assertTrue(EarlyPerks.onWorldStart("World 1", TESTER, file));
        assertFalse(EarlyPerks.onWorldStart("World 1", OTHER, file), "someone else on this computer");
    }

    @Test
    @DisplayName("a start that never happened turns nothing on in another world")
    void cancelledStart() {
        EarlyPerks.arm("World 2");
        assertFalse(EarlyPerks.onWorldStart("Old save", TESTER, file));
        assertFalse(EarlyPerks.onWorldStart("World 2", TESTER, file), "used up by the world that did start");
        assertTrue(Files.notExists(file));
    }

    @Test
    @DisplayName("a second player joins the first in the file")
    void twoPlayers() {
        EarlyPerks.arm("a");
        EarlyPerks.onWorldStart("a", TESTER, file);
        EarlyPerks.arm("b");
        EarlyPerks.onWorldStart("b", OTHER, file);
        EarlyPerks.resetForTests();
        assertTrue(EarlyPerks.onWorldStart("c", TESTER, file));
        assertTrue(EarlyPerks.onWorldStart("c", OTHER, file));
    }

    @Test
    @DisplayName("a world with no owner, a dedicated server, never has them early")
    void noOwner() {
        EarlyPerks.arm("world");
        assertFalse(EarlyPerks.onWorldStart("world", null, file));
    }

    @Test
    @DisplayName("perks are on in the world, whatever the relay says, but that is not the launch")
    void perksOn() {
        assumeFalse(PerksLaunch.LAUNCHED, "perks are on for everyone: nothing left to decide");
        PerksLaunch.latch(true);
        PerksLiveAnswer.resetForTests(false);
        assertTrue(PerksLaunch.live());
        assertTrue(PerksGate.isOn());
        assertFalse(PerksGate.isTestWorld(), "a live run");
        assertFalse(PerksLaunch.released());
        PerksLaunch.unlatch();
        PerksLaunch.latch(false);
        assertFalse(PerksGate.isOn());
    }

    @Test
    @DisplayName("the menus know the local player has them; someone else's server still decides for itself")
    void menusAndServers() {
        assumeFalse(PerksLaunch.LAUNCHED, "perks are on for everyone: nothing left to decide");
        EarlyPerks.arm("w");
        EarlyPerks.onWorldStart("w", TESTER, file);
        assertFalse(PerksLaunch.live());
        EarlyPerks.setLocalPlayer(TESTER);
        assertTrue(PerksLaunch.live());
        assertTrue(PerksGate.isOnClient());
        PerksLaunch.setInRemoteWorld(true);
        assertFalse(PerksLaunch.live());
        assertFalse(PerksGate.isOnClient());
    }

    @Test
    @DisplayName("a damaged file reads nobody")
    void damaged() throws IOException {
        for (String junk : new String[] {"", "x", "[]", "{}", "{\"players\":3}", "{\"players\":[\"me\"]}"}) {
            EarlyPerks.resetForTests();
            Files.createDirectories(file.getParent());
            Files.writeString(file, junk);
            assertFalse(EarlyPerks.onWorldStart("w", TESTER, file), junk);
        }
    }

    @Test
    @DisplayName("a dev build told to keep perks off keeps them off")
    void devOverride() {
        System.setProperty(PerksLiveAnswer.DEV_OVERRIDE_PROPERTY, "false");
        EarlyPerks.arm("w");
        assertEquals(!DungeonTrain.isDevBuild(), EarlyPerks.onWorldStart("w", TESTER, file));
    }
}
