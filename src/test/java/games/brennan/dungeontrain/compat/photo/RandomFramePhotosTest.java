package games.brennan.dungeontrain.compat.photo;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RandomFramePhotosTest {

    @Test
    void sameCellSameSeedPicksTheSamePhoto() {
        assertEquals(RandomFramePhotos.seedFor(42L, 7, new BlockPos(1, 2, 3)),
            RandomFramePhotos.seedFor(42L, 7, new BlockPos(1, 2, 3)));
    }

    @Test
    void neighbouringFramesAndCarriagesDiffer() {
        long base = RandomFramePhotos.seedFor(42L, 7, new BlockPos(1, 2, 3));
        assertNotEquals(base, RandomFramePhotos.seedFor(42L, 7, new BlockPos(2, 2, 3)));
        assertNotEquals(base, RandomFramePhotos.seedFor(42L, 8, new BlockPos(1, 2, 3)));
        assertNotEquals(base, RandomFramePhotos.seedFor(43L, 7, new BlockPos(1, 2, 3)));
    }

    @Test
    void testPhotoHasSkyAboveAndHillsBelow() {
        assertNotEquals(TestFramePhoto.colourAt(5, 2), TestFramePhoto.colourAt(5, 62));
    }

    @Test
    void roomBoxIsInclusiveOfBothCorners() {
        BlockPos min = new BlockPos(10, 0, -5);
        BlockPos max = new BlockPos(20, 6, 9);
        assertTrue(RandomFramePhotos.insideBox(min, min, max));
        assertTrue(RandomFramePhotos.insideBox(max, min, max));
        assertFalse(RandomFramePhotos.insideBox(max.east(), min, max));
        assertFalse(RandomFramePhotos.insideBox(min.below(), min, max));
    }

    @Test
    void copyPickSpreadsAcrossThePoolAndHandlesNegativeSeeds() {
        assertEquals(3, SharedPhotos.pickIndex(13L, 5));
        assertEquals(2, SharedPhotos.pickIndex(-3L, 5));
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int x = 0; x < 9; x++) {
            seen.add(SharedPhotos.pickIndex(RandomFramePhotos.seedFor(42L, 7, new BlockPos(x, 2, 3)), 6));
        }
        assertTrue(seen.size() > 1, "copy frames should not all show one photo");
    }
}
