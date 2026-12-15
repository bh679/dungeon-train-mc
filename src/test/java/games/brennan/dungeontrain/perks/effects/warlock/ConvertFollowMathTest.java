package games.brennan.dungeontrain.perks.effects.warlock;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConvertFollowMathTest {

    private static double sqr(double blocks) {
        return blocks * blocks;
    }

    @Test
    @DisplayName("idle: stays under 10 blocks, walks from 10 at any distance")
    void idle() {
        assertFalse(ConvertFollowMath.startsWalking(sqr(9.9), false));
        assertTrue(ConvertFollowMath.startsWalking(sqr(10), false));
        assertTrue(ConvertFollowMath.startsWalking(sqr(40), false));
    }

    @Test
    @DisplayName("walking goes on until 2 blocks away")
    void walking() {
        assertTrue(ConvertFollowMath.keepsWalking(sqr(5), false));
        assertFalse(ConvertFollowMath.keepsWalking(sqr(2), false));
    }

    @Test
    @DisplayName("fighting: never walks off from its fight")
    void fighting() {
        assertFalse(ConvertFollowMath.startsWalking(sqr(40), true));
        assertFalse(ConvertFollowMath.keepsWalking(sqr(5), true));
    }
}
