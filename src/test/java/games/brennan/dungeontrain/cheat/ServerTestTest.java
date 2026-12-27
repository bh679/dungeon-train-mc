package games.brennan.dungeontrain.cheat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.player.DifficultyPartition;
import net.minecraft.world.Difficulty;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Server Test: which worlds are marked, and that a marked world is held to its own profile. */
class ServerTestTest {

    @AfterEach
    void reset() {
        ServerTest.setWorldForTests(false);
        PerksGate.setTestWorldForTests(false);
    }

    @Test
    @DisplayName("only a dedicated server marks a world, and only while the switch is on")
    void marksDedicatedOnly() {
        assertTrue(ServerTest.marks(true, true));
        assertFalse(ServerTest.marks(true, false), "singleplayer and LAN worlds are never marked");
        assertFalse(ServerTest.marks(false, true), "the release that ends testing stops marking");
        assertFalse(ServerTest.marks(false, false));
    }

    @Test
    @DisplayName("servers are still being tested: the switch is on")
    void switchIsOn() {
        // Flip this with ServerTest.ACTIVE, docs/guides/server.md and boot-check.sh, in the release that ends testing.
        assertTrue(ServerTest.ACTIVE);
    }

    @Test
    @DisplayName("the Server Test profile is no difficulty's and not the perks test one")
    void profileIsItsOwn() {
        for (Difficulty d : Difficulty.values()) {
            assertNotEquals(DifficultyPartition.keyFor(d), ServerTest.PROFILE);
        }
        assertNotEquals(PerksGate.TEST_PROFILE, ServerTest.PROFILE);
    }

    @Test
    @DisplayName("a marked world is apart and held to the Server Test profile")
    void markedWorldIsApart() {
        assertFalse(OffRecordWorld.isApart());
        assertNull(OffRecordWorld.profile());
        assertEquals("hard", OffRecordWorld.profileOr("hard"));

        ServerTest.setWorldForTests(true);
        assertTrue(OffRecordWorld.isApart());
        assertTrue(RunIntegrity.isOffRecordWorld(), "nothing from a Server Test world reaches the record");
        assertEquals(ServerTest.PROFILE, OffRecordWorld.profile());
        assertEquals(ServerTest.PROFILE, OffRecordWorld.profileOr("hard"));
    }

    @Test
    @DisplayName("a perks test world on a server is Server Test first")
    void serverTestWinsOverPerksTest() {
        assertEquals(PerksGate.TEST_PROFILE, OffRecordWorld.heldProfile(false, true));
        assertEquals(ServerTest.PROFILE, OffRecordWorld.heldProfile(true, true));
        assertEquals(ServerTest.PROFILE, OffRecordWorld.heldProfile(true, false));
        assertNull(OffRecordWorld.heldProfile(false, false));

        PerksGate.setTestWorldForTests(true);
        assertEquals(PerksGate.TEST_PROFILE, OffRecordWorld.profile());
        ServerTest.setWorldForTests(true);
        assertEquals(ServerTest.PROFILE, OffRecordWorld.profile());
    }
}
