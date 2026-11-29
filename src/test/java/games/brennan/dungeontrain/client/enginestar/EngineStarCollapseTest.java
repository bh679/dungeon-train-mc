package games.brennan.dungeontrain.client.enginestar;

import games.brennan.dungeontrain.perks.PerkTree;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarCollapseTest {

    private static final Vec3 START = new Vec3(10.5, 70.0, -3.5);
    private static final double FLOOR = 68.0;

    @Test
    void delaysStayInRangeAndTheEngineGoesLast() {
        for (int i = 0; i < 200; i++) {
            double d = EngineStarCollapse.delay("p" + i);
            assertTrue(d >= 0 && d <= EngineStarCollapse.MAX_DELAY, "delay " + d);
            assertTrue(d < EngineStarCollapse.delay(PerkTree.ROOT));
        }
    }

    @Test
    void aStarHoldsStillUntilItsDelay() {
        String id = "p7";
        Vec3 at = EngineStarCollapse.position(id, START, EngineStarCollapse.delay(id), FLOOR);
        assertEquals(START.y, at.y, 1e-9);
    }

    @Test
    void starsOnlyEverFallAndLandOnTheFloor() {
        String id = "p3";
        double last = START.y;
        for (double age = 0; age <= EngineStarCollapse.DURATION; age += 0.05) {
            double y = EngineStarCollapse.position(id, START, age, FLOOR).y;
            assertTrue(y <= last + 1e-9, "rose at " + age);
            assertTrue(y >= FLOOR + EngineStarCollapse.FLOOR_LIFT - 1e-9, "under the floor at " + age);
            last = y;
        }
        assertEquals(FLOOR + EngineStarCollapse.FLOOR_LIFT, last, 1e-9);
    }

    @Test
    void aStarAlreadyBelowTheLandingStaysPut() {
        Vec3 low = new Vec3(0, FLOOR + 0.01, 0);
        assertEquals(low.y, EngineStarCollapse.position("p1", low, 1.5, FLOOR).y, 1e-9);
    }

    @Test
    void pathsSnapBeforeStarsFade() {
        assertEquals(1.0, EngineStarCollapse.pathAlpha(0), 1e-9);
        assertEquals(0.0, EngineStarCollapse.pathAlpha(EngineStarCollapse.PATHS_SNAP), 1e-9);
        assertEquals(1.0, EngineStarCollapse.starAlpha(EngineStarCollapse.PATHS_SNAP), 1e-9);
    }

    @Test
    void starsFadeToNothingAtTheEnd() {
        double last = 1.0;
        for (double age = 0; age <= EngineStarCollapse.DURATION; age += 0.05) {
            double a = EngineStarCollapse.starAlpha(age);
            assertTrue(a <= last + 1e-9 && a >= 0 && a <= 1);
            last = a;
        }
        assertEquals(0.0, EngineStarCollapse.starAlpha(EngineStarCollapse.DURATION), 1e-9);
        assertTrue(EngineStarCollapse.done(EngineStarCollapse.DURATION));
        assertTrue(!EngineStarCollapse.done(EngineStarCollapse.DURATION - 0.01));
    }

    @Test
    void fallMovesEveryStarAndDropsTheNames() {
        EngineStarScene scene = new EngineStarScene(BlockPos.ZERO,
            Map.of(PerkTree.ROOT, new Vec3(0.5, EngineStarScene.EYE, 0.5), "p2", new Vec3(1.5, 3.0, 0.5)),
            Map.of("c1", new Vec3(2, 2, 2)), null, null, EngineStarRise.SETTLED);
        EngineStarScene later = EngineStarCollapse.fall(scene, 1.5);
        assertEquals(scene.stars().keySet(), later.stars().keySet());
        assertTrue(later.classes().isEmpty());
        assertTrue(later.stars().get("p2").y < 3.0);
        assertEquals(EngineStarCollapse.FLOOR_LIFT, later.stars().get("p2").y, 1e-9);
    }
}
