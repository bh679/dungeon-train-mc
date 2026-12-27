package games.brennan.dungeontrain.ship.sable;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A husk's box as projectiles see it (0.3 wider each way), on a train moving +X at 0.1 blocks a tick. */
class CarriedTargetSweepTest {

    private static final AABB MOB = new AABB(-0.6, -0.3, -0.6, 0.6, 2.25, 0.6);
    private static final Vec3 STEP = new Vec3(0.1, 0, 0);

    private static Vec3 at(double x) {
        return new Vec3(x, 1, 0);
    }

    @Test
    void hitsMobCarriedOntoTheShot() {
        // Measured in game: stopped at 0.601, carried to 0.501, then flew out of the back.
        assertFalse(MOB.clip(at(0.501), at(-0.871)).isPresent());
        assertTrue(CarriedTargetSweep.clip(MOB, at(0.501), at(-0.871), STEP).isPresent());
    }

    @Test
    void hitsMobCarriedSidewaysOntoTheShot() {
        // Fired across the train from the ground, so without the train's own speed.
        Vec3 from = new Vec3(0.52, 1, -0.5);
        Vec3 to = new Vec3(0.52, 1, 2.5);
        assertFalse(MOB.clip(from, to).isPresent());
        assertTrue(CarriedTargetSweep.clip(MOB, from, to, STEP).isPresent());
    }

    @Test
    void ignoresShotThatWasAlreadyInside() {
        // Its own shot leaving the shooter, or an arrow that bounced off it last tick.
        assertFalse(CarriedTargetSweep.clip(MOB, at(0.3), at(-1.2), STEP).isPresent());
        assertFalse(CarriedTargetSweep.clip(MOB, at(0.3), at(1.8), STEP).isPresent());
    }

    @Test
    void ignoresShotThatAlreadyLeftOrFellShort() {
        assertFalse(CarriedTargetSweep.clip(MOB, at(-0.8), at(-2.2), STEP).isPresent());
        assertFalse(CarriedTargetSweep.clip(MOB, at(2.5), at(1.1), STEP).isPresent());
    }

    @Test
    void ignoresBouncedArrowTheMobCatchesUpWith() {
        Vec3 fastStep = new Vec3(0.3, 0, 0);
        assertTrue(CarriedTargetSweep.clip(MOB, at(0.4), at(-2.3), fastStep).isPresent());
        assertFalse(CarriedTargetSweep.clip(MOB, at(0.4), at(0.67), fastStep).isPresent());
    }

    @Test
    void ignoresCarriageThatWasPlacedElsewhere() {
        assertFalse(CarriedTargetSweep.clip(MOB, at(0.501), at(-0.871), at(500)).isPresent());
    }
}
