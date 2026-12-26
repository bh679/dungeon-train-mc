package games.brennan.dungeontrain.event;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FriendlySweepTest {

    @Test
    void friendsAreSpared() {
        assertTrue(FriendlySweep.isFriend(6.1f));
        assertTrue(FriendlySweep.isFriend(10f));
    }

    @Test
    void exactlyTheThresholdIsNotAFriendYet() {
        assertFalse(FriendlySweep.isFriend(RunStatsEvents.FRIEND_FEELING_MIN));
    }

    @Test
    void neutralAndHostileMobsAreSwept() {
        assertFalse(FriendlySweep.isFriend(5f));
        assertFalse(FriendlySweep.isFriend(0f));
    }
}
