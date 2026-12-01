package games.brennan.dungeontrain.client.constellation;

import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConstellationOcclusionTest {

    @Test
    void walksEveryCellAlongAnAxis() {
        List<int[]> cells = ConstellationOcclusion.cells(new Vec3(0.5, 0.5, 0.5), new Vec3(0.5, 4.5, 0.5));
        assertEquals(5, cells.size());
        assertArrayEquals(new int[] {0, 4, 0}, cells.get(4));
    }

    @Test
    void diagonalStepsOneFaceAtATime() {
        List<int[]> cells = ConstellationOcclusion.cells(new Vec3(0.5, 0.5, 0.5), new Vec3(3.5, 3.2, 0.5));
        for (int i = 1; i < cells.size(); i++) {
            int[] a = cells.get(i - 1), b = cells.get(i);
            int moved = Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
            assertEquals(1, moved, "each step crosses exactly one face");
        }
        assertArrayEquals(new int[] {3, 3, 0}, cells.get(cells.size() - 1));
    }

    @Test
    void negativeDirectionsWork() {
        List<int[]> cells = ConstellationOcclusion.cells(new Vec3(0.5, 0.5, 0.5), new Vec3(-2.5, 0.5, -1.5));
        assertArrayEquals(new int[] {-3, 0, -2}, cells.get(cells.size() - 1));
    }

    @Test
    void aWalkStopsWhereTheVisitorSaysSo() {
        List<int[]> seen = new java.util.ArrayList<>();
        ConstellationOcclusion.walk(new Vec3(0.5, 0.5, 0.5), new Vec3(0.5, 9.5, 0.5), c -> {
            seen.add(c.clone());
            return c[1] < 3;
        });
        assertEquals(4, seen.size(), "the stopping cell is visited, nothing past it");
        assertArrayEquals(new int[] {0, 3, 0}, seen.get(3));
    }

    @Test
    void aRayWalksUpToTheFirstSolidThenAlongItsSkinOnly() {
        // A solid slab, y 2..4, everywhere; the column x=0 is open above y 4.
        ConstellationOcclusion.Cells cells = (x, y, z) -> y >= 2 && y <= 4;
        boolean[] inSolid = {false};
        assertTrue(ConstellationOcclusion.goesOn(false, new int[] {0, 0, 0}, cells, inSolid), "open air: on");
        assertTrue(ConstellationOcclusion.goesOn(false, new int[] {0, 1, 0}, cells, inSolid));
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 2, 0}, cells, inSolid), "first solid: on");
        assertTrue(inSolid[0]);
        assertFalse(ConstellationOcclusion.goesOn(true, new int[] {0, 3, 0}, cells, inSolid), "buried: stop");
    }

    @Test
    void aRayStopsWhenItComesOutOfTheSolid() {
        ConstellationOcclusion.Cells cells = (x, y, z) -> y == 2;
        boolean[] inSolid = {false};
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 2, 0}, cells, inSolid));
        assertFalse(ConstellationOcclusion.goesOn(false, new int[] {0, 3, 0}, cells, inSolid), "out the far side: stop");
    }

    @Test
    void aRayFollowsTheSkinAlongAWall() {
        // A wall at z 4..9, open in front (z < 4): its front layer is skin, behind it buried.
        ConstellationOcclusion.Cells cells = (x, y, z) -> z >= 4 && z <= 9;
        boolean[] inSolid = {false};
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 5, 4}, cells, inSolid));
        assertTrue(ConstellationOcclusion.goesOn(true, new int[] {0, 6, 4}, cells, inSolid), "front layer: on");
        assertFalse(ConstellationOcclusion.goesOn(true, new int[] {0, 6, 5}, cells, inSolid), "behind it: stop");
    }

    @Test
    void cellsThePlayerIsInsideAreKnown() {
        net.minecraft.world.phys.AABB body = new net.minecraft.world.phys.AABB(0.2, 64, 0.2, 0.8, 65.8, 0.8);
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationOcclusion.inside(body, new int[] {0, 64, 0}));
        org.junit.jupiter.api.Assertions.assertTrue(ConstellationOcclusion.inside(body, new int[] {0, 65, 0})); // head
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationOcclusion.inside(body, new int[] {0, 66, 0}));
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationOcclusion.inside(body, new int[] {1, 64, 0}));
        org.junit.jupiter.api.Assertions.assertFalse(ConstellationOcclusion.inside(null, new int[] {0, 64, 0}));
    }
}
