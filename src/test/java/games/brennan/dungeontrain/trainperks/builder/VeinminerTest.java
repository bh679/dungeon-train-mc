package games.brennan.dungeontrain.trainperks.builder;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VeinminerTest {

    private static final BlockPos START = new BlockPos(10, 64, 10);

    @Test
    @DisplayName("3 more blocks per point on top of the one mined")
    void counts() {
        assertEquals(0, Veinminer.extraBlocks(0));
        assertEquals(0, Veinminer.extraBlocks(-2));
        assertEquals(1, Veinminer.blocksAtOnce(0));
        assertEquals(4, Veinminer.blocksAtOnce(1));
        assertEquals(7, Veinminer.blocksAtOnce(2));
        assertEquals(31, Veinminer.blocksAtOnce(10));
    }

    @Test
    @DisplayName("takes the nearest joined cells and stops at the limit")
    void nearestFirst() {
        List<BlockPos> wall = Veinminer.joined(START, 8, p -> p.getZ() == 10);
        assertEquals(8, wall.size());
        assertFalse(wall.contains(START));
        assertTrue(wall.stream().allMatch(p -> Math.max(Math.abs(p.getX() - START.getX()), Math.abs(p.getY() - START.getY())) == 1), "the ring round the mined block first");
        assertEquals(Set.of(START.above(), START.below(), START.east(), START.west()), Set.copyOf(wall.subList(0, 4)));
    }

    @Test
    @DisplayName("corners join, gaps do not")
    void corners() {
        BlockPos corner = START.offset(1, 1, 1);
        BlockPos beyond = START.offset(2, 2, 2);
        BlockPos apart = START.offset(-2, 0, 0);
        Set<BlockPos> ore = Set.of(corner, beyond, apart);
        assertEquals(List.of(corner, beyond), Veinminer.joined(START, 30, ore::contains));
    }

    @Test
    @DisplayName("nothing without points or without neighbours")
    void empty() {
        assertEquals(List.of(), Veinminer.joined(START, 0, p -> true));
        assertEquals(List.of(), Veinminer.joined(START, 30, p -> false));
    }
}
