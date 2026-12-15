package games.brennan.dungeontrain.perks.effects.trader;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PersuadeEnemyTest {

    private static final float ZOMBIE = 20F;
    private static final float RAVAGER = 100F;
    private static final float WARDEN = 500F;

    @Test
    void nothingWithoutThePerk() {
        assertEquals(0, PersuadeEnemy.ticks(0, ZOMBIE));
        assertEquals(0, PersuadeEnemy.ticks(-1, ZOMBIE));
    }

    @Test
    @DisplayName("a zombie gets 10 s plus 5 s a point")
    void tenHeartMob() {
        assertEquals(15.0, PersuadeEnemy.seconds(1, ZOMBIE), 1e-9);
        assertEquals(25.0, PersuadeEnemy.seconds(3, ZOMBIE), 1e-9);
        assertEquals(35.0, PersuadeEnemy.seconds(5, ZOMBIE), 1e-9);
        assertEquals(60.0, PersuadeEnemy.seconds(10, ZOMBIE), 1e-9);
        assertEquals(300, PersuadeEnemy.ticks(1, ZOMBIE));
    }

    @Test
    void biggerMobsForLess() {
        assertEquals(6.7, PersuadeEnemy.seconds(1, RAVAGER), 0.05);
        assertEquals(26.8, PersuadeEnemy.seconds(10, RAVAGER), 0.05);
        assertEquals(3.0, PersuadeEnemy.seconds(1, WARDEN), 1e-9);
        assertEquals(12.0, PersuadeEnemy.seconds(10, WARDEN), 1e-9);
    }

    @Test
    @DisplayName("it goes by the health left, and stays finite at none")
    void woundedMobsForLonger() {
        assertEquals(30.0, PersuadeEnemy.seconds(1, ZOMBIE / 4), 1e-9);
        assertTrue(PersuadeEnemy.seconds(1, 0.01F) < 70.0);
    }
}
