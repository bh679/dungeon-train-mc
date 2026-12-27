package games.brennan.dungeontrain.compat;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@link SpearChargeFrame#inAttackerFrame}: a spear charge's relative speed on a moving train matches
 * the same charge on the ground, whichever way the player faces.
 */
final class SpearChargeFrameTest {

    private static final double EPS = 1e-9;
    /** Train heading +x at 2 blocks/s. */
    private static final Vec3 TRAIN = new Vec3(2, 0, 0);
    /** Sprinting speed, comfortably over the spear's 4.6 blocks/s damage threshold. */
    private static final double SPRINT = 5.6;

    /** Relative speed along {@code look}, as {@code KineticWeapon#damageEntities} computes it. */
    private static double closing(Vec3 look, Vec3 attacker, Vec3 target) {
        return Math.max(0.0, look.dot(attacker) - look.dot(target));
    }

    /** A player's reading leaves the carry out; a riding mob's world step includes it. */
    private static double trainCharge(Vec3 look) {
        Vec3 player = SpearChargeFrame.inAttackerFrame(look.scale(SPRINT), true, TRAIN, TRAIN);
        Vec3 mob = SpearChargeFrame.inAttackerFrame(TRAIN, false, TRAIN, TRAIN);
        return closing(look, player, mob);
    }

    @Test
    @DisplayName("charging toward the front of the train closes at sprint speed, not sprint minus train")
    void forwardChargeOnTrain() {
        assertEquals(SPRINT, trainCharge(new Vec3(1, 0, 0)), EPS);
    }

    @Test
    @DisplayName("charging toward the back gets no free train-speed bonus")
    void backwardChargeOnTrain() {
        assertEquals(SPRINT, trainCharge(new Vec3(-1, 0, 0)), EPS);
    }

    @Test
    @DisplayName("standing still on the train closes on a riding mob at zero")
    void standingOnTrain() {
        Vec3 look = new Vec3(1, 0, 0);
        Vec3 player = SpearChargeFrame.inAttackerFrame(Vec3.ZERO, true, TRAIN, TRAIN);
        Vec3 mob = SpearChargeFrame.inAttackerFrame(TRAIN, false, TRAIN, TRAIN);
        assertEquals(0.0, closing(look, player, mob), EPS);
    }

    @Test
    @DisplayName("a still mob beside the track is closed on at the train's speed")
    void groundMobFromTrain() {
        Vec3 look = new Vec3(1, 0, 0);
        Vec3 player = SpearChargeFrame.inAttackerFrame(Vec3.ZERO, true, TRAIN, TRAIN);
        Vec3 mob = SpearChargeFrame.inAttackerFrame(Vec3.ZERO, false, Vec3.ZERO, TRAIN);
        assertEquals(2.0, closing(look, player, mob), EPS);
    }

    @Test
    @DisplayName("off a train every reading passes through unchanged")
    void offTrainUnchanged() {
        Vec3 known = new Vec3(1.5, -0.25, 3);
        assertEquals(known, SpearChargeFrame.inAttackerFrame(known, true, Vec3.ZERO, Vec3.ZERO));
        assertEquals(known, SpearChargeFrame.inAttackerFrame(known, false, Vec3.ZERO, Vec3.ZERO));
    }
}
