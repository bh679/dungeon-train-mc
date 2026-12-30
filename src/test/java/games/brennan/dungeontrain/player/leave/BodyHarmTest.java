package games.brennan.dungeontrain.player.leave;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BodyHarmTest {

    @Test
    void aHostileMobActingForItselfMayHurtABody() {
        assertTrue(BodyHarm.allowed(true, false, false, false, false));
    }

    @Test
    void nothingThatIsNotAHostileMobMay() {
        // a player, the world (no attacker at all), a golem, a wolf nobody owns
        assertFalse(BodyHarm.allowed(false, false, false, false, false));
    }

    @Test
    void aPlayersMinionMayNot() {
        assertFalse(BodyHarm.allowed(true, true, false, false, false));
    }

    @Test
    void aMobAPlayerConvertedMayNot() {
        assertFalse(BodyHarm.allowed(true, false, true, false, false));
    }

    @Test
    void anOwnedMobMayNot() {
        assertFalse(BodyHarm.allowed(true, false, false, true, false));
    }

    @Test
    void oneBodyMayNotHurtAnother() {
        assertFalse(BodyHarm.allowed(true, false, false, false, true));
    }
}
