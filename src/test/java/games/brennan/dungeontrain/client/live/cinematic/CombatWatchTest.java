package games.brennan.dungeontrain.client.live.cinematic;

import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CombatWatchTest {

    @Test
    @DisplayName("Quiet only five seconds after the last blow, with no hostile mob near")
    void quiet() {
        assertFalse(CombatWatch.quiet(1000, 1000, false));
        assertFalse(CombatWatch.quiet(1099, 1000, false));
        assertTrue(CombatWatch.quiet(1100, 1000, false));
    }

    @Test
    @DisplayName("A hostile mob close by is never quiet, however long since the last blow")
    void hostileNear() {
        assertFalse(CombatWatch.quiet(100_000, 0, true));
    }

    @Test
    @DisplayName("A mob counts as near within ten blocks of anywhere on the way")
    void nearTheWay() {
        AABB way = new AABB(0, 0, 0, 8, 2, 1);
        assertTrue(CombatWatch.inRange(way, new AABB(17.5, 0, 0, 18.1, 2, 1)));
        assertFalse(CombatWatch.inRange(way, new AABB(18.5, 0, 0, 19.1, 2, 1)));
        assertTrue(CombatWatch.inRange(way, new AABB(4, 0, 10, 4.6, 2, 10.6)));
    }
}
