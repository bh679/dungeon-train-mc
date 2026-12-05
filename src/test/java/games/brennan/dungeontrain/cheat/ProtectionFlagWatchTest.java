package games.brennan.dungeontrain.cheat;

import net.minecraft.world.level.GameType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ProtectionFlagWatchTest {

    @Test
    void liveSurvivalAndAdventureRunsLoseEitherFlag() {
        for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.ADVENTURE}) {
            assertTrue(ProtectionFlagWatch.shouldClear(mode, true, false, false));
            assertTrue(ProtectionFlagWatch.shouldClear(mode, false, true, false));
            assertTrue(ProtectionFlagWatch.shouldClear(mode, true, true, false));
        }
    }

    @Test
    void freePlayKeepsWhatThePlayerConsentedTo() {
        assertFalse(ProtectionFlagWatch.shouldClear(GameType.SURVIVAL, true, true, true));
    }

    @Test
    void creativeAndSpectatorAreVanillasToManage() {
        assertFalse(ProtectionFlagWatch.shouldClear(GameType.CREATIVE, true, true, false));
        assertFalse(ProtectionFlagWatch.shouldClear(GameType.SPECTATOR, true, true, false));
    }

    @Test
    void nothingToClearWithoutAFlag() {
        assertFalse(ProtectionFlagWatch.shouldClear(GameType.SURVIVAL, false, false, false));
    }
}
