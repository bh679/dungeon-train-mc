package games.brennan.dungeontrain.cheat;

import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The dedicated-server rules that need no live server: which runs a cheat command reaches, and that
 * the world-wide answers stand aside there and nowhere else.
 */
class SharedWorldFairPlayTest {

    @AfterEach
    void reset() {
        SharedWorldFairPlay.setActiveForTest(false);
        OperatorIntegrity.setDetectedForTest(null);
    }

    @Test
    @DisplayName("A player away during a cheat command is reached at their next login")
    void awayPlayerMissedAnEvent() {
        assertTrue(SharedWorldFairPlay.missed(true, 2, 3));
    }

    @Test
    @DisplayName("A player already up to date is not stamped again")
    void upToDatePlayerNotStamped() {
        assertFalse(SharedWorldFairPlay.missed(true, 3, 3));
    }

    @Test
    @DisplayName("A player new to the world starts level, whatever happened before they came")
    void newPlayerStartsLevel() {
        assertFalse(SharedWorldFairPlay.missed(false, 0, 7));
    }

    @Test
    @DisplayName("An operator online is everyone's Free Play on an integrated server only")
    void operatorSessionRuleIsIntegratedOnly() {
        OperatorIntegrity.setDetectedForTest(List.of("admin"));
        assertTrue(OperatorIntegrity.isSessionFreePlay());
        SharedWorldFairPlay.setActiveForTest(true);
        assertFalse(OperatorIntegrity.isSessionFreePlay());
    }

    @Test
    @DisplayName("Off by default, so singleplayer and LAN keep their rules")
    void offByDefault() {
        assertFalse(SharedWorldFairPlay.isActive());
    }

    @Test
    @DisplayName("On a server another player's cheat is told as happening during your run")
    void thirdPersonForRunUsesRunLines() {
        Component told = PlayerFreePlayIntegrity.thirdPersonForRun("Alex",
            Component.translatable("chat.dungeontrain.free_play.cause.command", "/give"));
        TranslatableContents tc = (TranslatableContents) told.getContents();
        assertEquals("chat.dungeontrain.free_play.cause.player_used_run", tc.getKey());
        assertEquals("Alex", tc.getArgs()[0]);
        assertEquals("/give", tc.getArgs()[1]);
    }

    @Test
    @DisplayName("A cause with nothing to retell still names who, for the run")
    void thirdPersonForRunFallsBackToName() {
        Component told = PlayerFreePlayIntegrity.thirdPersonForRun("Alex", null);
        assertEquals("chat.dungeontrain.free_play.cause.player_run",
            ((TranslatableContents) told.getContents()).getKey());
    }
}
