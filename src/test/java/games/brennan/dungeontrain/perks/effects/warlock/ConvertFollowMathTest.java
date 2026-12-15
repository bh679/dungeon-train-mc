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
    @DisplayName("idle: stays under 10 blocks, walks from 10, teleports from 12")
    void idle() {
        assertFalse(ConvertFollowMath.startsWalking(sqr(9.9), false));
        assertTrue(ConvertFollowMath.startsWalking(sqr(10), false));
        assertFalse(ConvertFollowMath.teleports(sqr(11.9), false));
        assertTrue(ConvertFollowMath.teleports(sqr(12), false));
    }

    @Test
    @DisplayName("walking goes on until 2 blocks away, or a fight starts")
    void walking() {
        assertTrue(ConvertFollowMath.keepsWalking(sqr(5), false));
        assertFalse(ConvertFollowMath.keepsWalking(sqr(2), false));
        assertFalse(ConvertFollowMath.keepsWalking(sqr(5), true));
    }

    @Test
    @DisplayName("fighting: holds its fight to 24 blocks, then teleports")
    void fighting() {
        assertFalse(ConvertFollowMath.startsWalking(sqr(20), true));
        assertFalse(ConvertFollowMath.teleports(sqr(24), true));
        assertTrue(ConvertFollowMath.teleports(sqr(24.1), true));
    }

    @Test
    @DisplayName("idle and below the deck off its player's train: comes back, however near")
    void fellOffTrain() {
        assertTrue(ConvertFollowMath.fellOffTrain(77, 79, true, false, false));
        assertFalse(ConvertFollowMath.fellOffTrain(77, 79, true, true, false), "a lower deck");
        assertFalse(ConvertFollowMath.fellOffTrain(78.5, 79, true, false, false), "stepping across");
        assertFalse(ConvertFollowMath.fellOffTrain(77, 79, false, false, false), "player on the ground");
        assertFalse(ConvertFollowMath.fellOffTrain(77, 79, true, false, true), "still fighting");
    }

    @Test
    @DisplayName("picks no fight beyond the distance it would be pulled back from")
    void targets() {
        assertTrue(ConvertFollowMath.mayFightAt(sqr(24)));
        assertFalse(ConvertFollowMath.mayFightAt(sqr(24.1)));
    }
}
