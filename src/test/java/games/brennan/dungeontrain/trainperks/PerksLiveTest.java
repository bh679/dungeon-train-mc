package games.brennan.dungeontrain.trainperks;

import games.brennan.dungeonperks.perks.PerksGate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/** The relay switching perks on in a version already installed. */
final class PerksLiveTest {

    @TempDir Path dir;

    @BeforeEach
    @AfterEach
    void reset() {
        PerksLiveAnswer.resetForTests(false);
        PerksLaunch.unlatch();
        PerksLaunch.setInRemoteWorld(false);
        PerksGate.clearClient();
    }

    @Test
    @DisplayName("a world keeps the answer it started with; the next one takes the new answer")
    void latchedPerWorld() {
        assumeFalse(PerksLaunch.LAUNCHED, "perks are on for everyone: nothing left to decide");
        PerksLaunch.latch(false);
        PerksLiveAnswer.resetForTests(true);
        assertFalse(PerksLaunch.live(), "open world: unchanged");
        assertFalse(PerksGate.isOn());
        PerksLaunch.unlatch();
        PerksLaunch.latch(false);
        assertTrue(PerksLaunch.live());
        assertTrue(PerksGate.isOn());
        PerksLiveAnswer.resetForTests(false);
        assertTrue(PerksGate.isOn(), "nor does it go off half-way");
    }

    @Test
    @DisplayName("on someone else's server only that server's answer counts")
    void remoteServerDecides() {
        assumeFalse(PerksLaunch.LAUNCHED, "perks are on for everyone: nothing left to decide");
        PerksLiveAnswer.resetForTests(true);
        assertTrue(PerksGate.isOnClient(), "title screen: this version has them");
        PerksLaunch.setInRemoteWorld(true);
        assertFalse(PerksGate.isOnClient());
        PerksGate.setClient(true);
        assertTrue(PerksGate.isOnClient());
    }

    @Test
    @DisplayName("only a clear yes or no is an answer")
    void parses() {
        assertEquals(true, PerksLiveFetcher.parse("{\"ok\":true,\"live\":true}"));
        assertEquals(false, PerksLiveFetcher.parse("{\"ok\":true,\"live\":false}"));
        for (String junk : new String[] {null, "", "x", "[]", "{", "{}", "{\"live\":\"true\"}", "{\"live\":null}", "{\"error\":\"not_found\"}"}) {
            assertNull(PerksLiveFetcher.parse(junk), String.valueOf(junk));
        }
    }

    @Test
    @DisplayName("the question carries the version, and is not asked without one")
    void query() {
        assertEquals("?dt=0.2610.0", PerksLiveFetcher.query(" 0.2610.0 "));
        assertNull(PerksLiveFetcher.query("?"));
        assertNull(PerksLiveFetcher.query(null));
    }

    @Test
    @DisplayName("a yes is kept on disk for this version and newer; a no removes it")
    void keptOnDisk() {
        Path file = dir.resolve("config").resolve(PerksLiveAnswer.FILE_NAME);
        PerksLiveAnswer.resetForTests(null);
        PerksLiveAnswer.accept(true, file, "0.2610.0");
        assertTrue(Files.exists(file));
        for (String[] c : new String[][] {{"0.2610.0", "y"}, {"0.2611.0", "y"}, {"1.0.0", "y"}, {"0.2609.0", "n"}, {"0.999.0", "n"}, {"?", "n"}}) {
            PerksLiveAnswer.resetForTests(null);
            PerksLiveAnswer.load(file, c[0]);
            assertEquals(c[1].equals("y"), PerksLiveAnswer.isYes(), c[0]);
        }
        PerksLiveAnswer.accept(false, file, "0.2610.0");
        assertTrue(Files.notExists(file));
        PerksLiveAnswer.resetForTests(null);
        PerksLiveAnswer.load(file, "0.2610.0");
        assertFalse(PerksLiveAnswer.isYes(), "never answered reads no");
    }

    @Test
    @DisplayName("a damaged file reads no")
    void damagedFile() {
        for (String junk : new String[] {"", "x", "[]", "{}", "{\"perksSince\":null}", "{\"perksSince\":\"soon\"}"}) {
            assertFalse(PerksLiveAnswer.keptYes(junk, "0.2610.0"), junk);
        }
    }
}
