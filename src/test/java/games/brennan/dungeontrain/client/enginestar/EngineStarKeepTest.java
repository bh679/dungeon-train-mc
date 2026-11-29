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
    void letsGoBeyondFourBlocksEvenWhenLookingStraightAtIt() {
        assertTrue(EngineStarKeep.keeps(EYE, off(0), northAt(3.9)));
        assertFalse(EngineStarKeep.keeps(EYE, off(0), northAt(4.1)));
    }

    @Test
    void insideTheClusterEveryWayIsFacing() {
        assertTrue(EngineStarKeep.keeps(EYE, off(180), northAt(1.0)));
        assertTrue(EngineStarKeep.keeps(EYE, off(90), northAt(2.4)));
    }

    @Test
    void closerIsMoreForgiving() {
        // at 3.5 blocks the cone is ~46°, at 2.8 blocks ~63°
        assertTrue(EngineStarKeep.keeps(EYE, off(30), northAt(3.5)));
        assertFalse(EngineStarKeep.keeps(EYE, off(60), northAt(3.5)));
        assertTrue(EngineStarKeep.keeps(EYE, off(60), northAt(2.8)));
    }

    @Test
    void letsGoWhenTheClusterIsBehind() {
        assertFalse(EngineStarKeep.keeps(EYE, off(180), northAt(3.0)));
    }
}
