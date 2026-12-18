package games.brennan.dungeontrain.client.constellation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

class ConstellationInsideTest {

    /** The carpet's 2x2 reach as the client samples it: does any point land in cell (0, 64, 0)? */
    private static boolean reaches(double x, double z) {
        double half = 0.3 + games.brennan.dungeontrain.perks.block.ConstellationBlocks.CARPET_REACH - 0.02;
        for (Vec3 p : ConstellationInside.samplePoints(new Vec3(x, 64, z), half, 1.8)) {
            if (Math.floor(p.x) == 0 && Math.floor(p.y) == 64 && Math.floor(p.z) == 0) return true;
        }
        return false;
    }

    @Test
    void theCarpetReachesHalfABlockPastEachSide() {
        // body 0.3 past an edge, off-centre on the other axis too (the case the corners alone missed)
        assertTrue(reaches(1.6, 0.5));
        assertTrue(reaches(-0.6, 0.5));
        assertTrue(reaches(0.5, 1.6));
        assertTrue(reaches(0.5, -0.6));
        assertTrue(reaches(1.6, 1.6)); // diagonal corner of the 2x2
        assertTrue(reaches(0.5, 0.5));
    }

    @Test
    void notPastTheReach() {
        assertFalse(reaches(1.9, 0.5));
        assertFalse(reaches(-0.9, 0.5));
        assertFalse(reaches(0.5, 1.9));
    }

    @Test
    void theReusedPointsAreTheGridsPointsExactly() {
        Vec3 feet = new Vec3(12.345678, 70.00001, -3.98765);
        for (double half : new double[] {0.28, 0.3 + games.brennan.dungeontrain.perks.block.ConstellationBlocks.CARPET_REACH - 0.02}) {
            Vec3[] grid = ConstellationInside.samplePoints(feet, half, 1.8);
            double[] flat = new double[grid.length * 3];
            ConstellationInside.fill(feet, half, 1.8, flat);
            for (int i = 0; i < grid.length; i++) {
                assertEquals(grid[i].x, flat[i * 3]);
                assertEquals(grid[i].y, flat[i * 3 + 1]);
                assertEquals(grid[i].z, flat[i * 3 + 2]);
            }
        }
    }
}
