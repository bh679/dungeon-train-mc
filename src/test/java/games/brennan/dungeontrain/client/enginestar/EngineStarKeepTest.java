package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EngineStarKeepTest {

    private static final Vec3 EYE = Vec3.ZERO;

    /** A look {@code degrees} off due north (−Z), turned toward +X. */
    private static Vec3 off(double degrees) {
        double r = Math.toRadians(degrees);
        return new Vec3(Math.sin(r), 0, -Math.cos(r));
    }

    private static Vec3 northAt(double blocks) {
        return new Vec3(0, 0, -blocks);
    }

    @Test
    void hidesBeyondKeepDistanceEvenWhenLookingStraightAtIt() {
        assertTrue(EngineStarKeep.keeps(EYE, off(0), northAt(EngineStarKeep.KEEP_DISTANCE - 0.1)));
        assertFalse(EngineStarKeep.keeps(EYE, off(0), northAt(EngineStarKeep.KEEP_DISTANCE + 0.1)));
    }

    @Test
    void keepsWhereTheStarPutsThePlayerAndAStepBack() {
        // it goes three blocks in front, so its centre starts about three off at eye height
        assertTrue(EngineStarKeep.keeps(EYE, off(0), northAt(3.0)));
        assertTrue(EngineStarKeep.keeps(EYE, off(10), northAt(4.5)));
    }

    @Test
    void twoBlocksAwayAndNinetyOffHides() {
        assertFalse(EngineStarKeep.keeps(EYE, off(90), northAt(2.0)));
        assertTrue(EngineStarKeep.keeps(EYE, off(40), northAt(2.0)));
        assertFalse(EngineStarKeep.keeps(EYE, off(50), northAt(2.0)));
    }

    @Test
    void furtherIsLessForgiving() {
        // 2.5 blocks: ~39°; 3.5 blocks: ~30°
        assertTrue(EngineStarKeep.keeps(EYE, off(35), northAt(2.5)));
        assertFalse(EngineStarKeep.keeps(EYE, off(35), northAt(3.5)));
        assertTrue(EngineStarKeep.keeps(EYE, off(25), northAt(3.5)));
    }

    @Test
    void hidesWhenTheClusterIsBehind() {
        assertFalse(EngineStarKeep.keeps(EYE, off(180), northAt(2.5)));
    }

    @Test
    void withinTwoBlocksAlwaysShows() {
        assertTrue(EngineStarKeep.keeps(EYE, off(180), northAt(0.05)));
        assertTrue(EngineStarKeep.keeps(EYE, off(180), northAt(1.0)));
        assertTrue(EngineStarKeep.keeps(EYE, off(90), northAt(1.99)));
    }
}
