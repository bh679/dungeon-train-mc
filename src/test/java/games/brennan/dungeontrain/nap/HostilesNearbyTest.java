package games.brennan.dungeontrain.nap;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which mobs, and how near, stop a player resting ({@link NapEligibility}). */
class HostilesNearbyTest {

    private static final BlockPos SPOT = new BlockPos(100, 64, -20);

    @Test
    void anyHostileBlocks() {
        assertTrue(NapEligibility.blocksRest(false, true, false));
    }

    @Test
    void calmEndermanOrZombifiedPiglinDoesNot() {
        assertFalse(NapEligibility.blocksRest(false, true, true));
    }

    @Test
    void anythingAfterThePlayerBlocks() {
        assertTrue(NapEligibility.blocksRest(true, true, true));
        assertTrue(NapEligibility.blocksRest(true, false, false));
    }

    @Test
    void peacefulMobDoesNot() {
        assertFalse(NapEligibility.blocksRest(false, false, false));
    }

    @Test
    void reachesTwelveBlocksAcrossAndFiveUpOrDown() {
        AABB area = NapEligibility.restArea(SPOT);
        double x = 100.5;
        double z = -19.5;
        assertTrue(area.contains(x + 11.9, 64, z));
        assertTrue(area.contains(x, 64, z - 11.9));
        assertFalse(area.contains(x + 12.1, 64, z));
        assertTrue(area.contains(x, 68.9, z));
        assertFalse(area.contains(x, 69.1, z));
        assertFalse(area.contains(x, 58.9, z));
    }
}
