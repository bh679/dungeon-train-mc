package games.brennan.dungeontrain.editor;

import net.minecraft.util.RandomSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The vault Luck table and Bad Luck rule in {@link VaultLuck}. */
final class VaultLuckTest {

    private static final int SAMPLES = 4000;

    private static void plan(float luck, boolean coin, int best, int basic) {
        assertEquals(new VaultLuck.Plan(best, basic), VaultLuck.planFor(luck, coin), "luck " + luck + " coin " + coin);
    }

    @Test
    @DisplayName("no luck, or Bad Luck: no extra rolls")
    void noLuck() {
        plan(0f, true, 0, 0);
        plan(0f, false, 0, 0);
        plan(-1f, true, 0, 0);
        plan(-3f, false, 0, 0);
    }

    @Test
    @DisplayName("Luck I: one roll, Best or Basic on the coin")
    void luckOne() {
        plan(1f, true, 1, 0);
        plan(1f, false, 0, 1);
    }

    @Test
    @DisplayName("Luck II: one Best, plus a Basic on the coin")
    void luckTwo() {
        plan(2f, true, 1, 1);
        plan(2f, false, 1, 0);
    }

    @Test
    @DisplayName("Luck III: one Best, plus one roll Best or Basic on the coin")
    void luckThree() {
        plan(3f, true, 2, 0);
        plan(3f, false, 1, 1);
    }

    @Test
    @DisplayName("Luck IV: two Best, plus a Basic on the coin")
    void luckFour() {
        plan(4f, true, 2, 1);
        plan(4f, false, 2, 0);
    }

    @Test
    @DisplayName("Luck V and up: two Best, plus one roll Best or Basic on the coin")
    void luckFive() {
        plan(5f, true, 3, 0);
        plan(5f, false, 2, 1);
        plan(20f, true, 3, 0);
        plan(20f, false, 2, 1);
    }

    @Test
    @DisplayName("a vault with no Best tier makes every roll Basic")
    void withoutBest() {
        assertEquals(new VaultLuck.Plan(0, 3), new VaultLuck.Plan(2, 1).withoutBest());
        assertEquals(3, new VaultLuck.Plan(2, 1).total());
    }

    private static double lostMean(float luck, int basic, int total) {
        RandomSource random = RandomSource.create(31L);
        long sum = 0;
        for (int i = 0; i < SAMPLES; i++) {
            int lost = VaultLuck.basicLostFor(luck, basic, total, random);
            assertTrue(lost >= 0 && lost <= basic && lost <= total - 1, "lost " + lost);
            sum += lost;
        }
        return sum / (double) SAMPLES;
    }

    @Test
    @DisplayName("Bad Luck holds back a quarter (I) or half (II+) of the Basic items, exact on average")
    void badLuckShares() {
        assertEquals(0.0, lostMean(0f, 8, 10));
        assertEquals(0.0, lostMean(2f, 8, 10));
        assertEquals(2.0, lostMean(-1f, 8, 10), 0.0);
        assertEquals(4.0, lostMean(-2f, 8, 10), 0.0);
        assertEquals(1.5, lostMean(-2f, 3, 5), 0.05);
        assertEquals(0.75, lostMean(-1f, 3, 5), 0.05);
        assertEquals(4.0, lostMean(-6f, 8, 10), 0.0);
    }

    @Test
    @DisplayName("Bad Luck never touches Best items and never empties the reward")
    void badLuckKeepsOne() {
        assertEquals(0.0, lostMean(-2f, 0, 3));
        assertEquals(0.0, lostMean(-2f, 1, 1));
        assertEquals(1.0, lostMean(-2f, 2, 2), 0.0);
    }
}
