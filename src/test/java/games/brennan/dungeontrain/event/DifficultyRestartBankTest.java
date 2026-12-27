package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.cheat.ServerTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a login on a dedicated server takes the carried items off a player, and when it must not. */
class DifficultyRestartBankTest {

    @Test
    @DisplayName("a server whose world became a Server Test world leaves its players their items")
    void enteringServerTestKeepsItems() {
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, "normal", ServerTest.PROFILE));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, "hard", ServerTest.PROFILE));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, ServerTest.PROFILE, ServerTest.PROFILE));
    }

    @Test
    @DisplayName("a real difficulty change still swaps, and items gathered in Server Test stay behind")
    void realChangesStillSwap() {
        assertTrue(DifficultyRestartBankEvents.shouldBank(true, "normal", "hard"));
        assertTrue(DifficultyRestartBankEvents.shouldBank(true, ServerTest.PROFILE, "normal"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, "", "normal"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(true, "normal", "normal"));
        assertFalse(DifficultyRestartBankEvents.shouldBank(false, "normal", "hard"));
    }
}
