package games.brennan.dungeontrain.event.friendly;

import games.brennan.dungeontrain.config.MultiplayerServerConfig;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FriendlyFireTest {

    private static final UUID ME = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID FRIEND = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void twoPlayersAreFriendsBothWays() {
        assertTrue(FriendlyFire.areFriends(ME, FRIEND));
        assertTrue(FriendlyFire.areFriends(FRIEND, ME));
    }

    @Test
    void myOwnSideIsNotThisRulesBusiness() {
        assertFalse(FriendlyFire.areFriends(ME, UUID.fromString(ME.toString())));
    }

    @Test
    void wildMobsAreNeitherHeldBackNorProtected() {
        assertFalse(FriendlyFire.areFriends(null, FRIEND));
        assertFalse(FriendlyFire.areFriends(ME, null));
        assertFalse(FriendlyFire.areFriends(null, null));
    }

    @Test
    void nothingIsBlockedWithoutTwoSides() {
        assertFalse(FriendlyFire.isBlocked(null, null));
    }

    @Test
    void friendsAreSafeUnlessTheServerSaysOtherwise() {
        assertFalse(MultiplayerServerConfig.DEFAULT_FRIENDLY_FIRE);
        assertFalse(MultiplayerServerConfig.friendlyFire());
    }
}
