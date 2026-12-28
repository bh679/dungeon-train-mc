package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoadingMenuMobPauseTest {

    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Test
    void pausedWhileTheOnlyPlayerIsOnTheMenu() {
        assertTrue(LoadingMenuMobPause.everyoneWaiting(Set.of(A), List.of(A)));
    }

    @Test
    void pausedWhileEveryPlayerIsOnTheMenu() {
        assertTrue(LoadingMenuMobPause.everyoneWaiting(Set.of(A, B), List.of(A, B)));
    }

    @Test
    void aJoinerNeverFreezesSomebodyElsesTrain() {
        assertFalse(LoadingMenuMobPause.everyoneWaiting(Set.of(B), List.of(A, B)));
    }

    @Test
    void notPausedWithNobodyWaitingOrNobodyOnline() {
        assertFalse(LoadingMenuMobPause.everyoneWaiting(Set.of(), List.of(A)));
        assertFalse(LoadingMenuMobPause.everyoneWaiting(Set.of(A), List.of()));
    }
}
