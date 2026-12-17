package games.brennan.dungeontrain.ship;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which blocks {@link CarriageDeck#isSupportedByTrain} looks at beyond the one under the centre. */
final class CarriageDeckFootCornersTest {

    private static Set<BlockPos> cells(double x, double z) {
        return CarriageDeck.footCorners(new AABB(x - 0.3, 79, z - 0.3, x + 0.3, 80.8, z + 0.3)).stream()
            .map(BlockPos::containing).collect(Collectors.toSet());
    }

    @Test
    @DisplayName("standing across an edge reads the blocks on both sides")
    void straddling_readsBothSides() {
        assertEquals(Set.of(new BlockPos(4, 79, 3), new BlockPos(5, 79, 3)), cells(5.1, 3.5));
    }

    @Test
    @DisplayName("standing flush against a neighbour does not read it")
    void flush_doesNotReadNeighbour() {
        assertEquals(Set.of(new BlockPos(5, 79, 3)), cells(5.3, 3.5));
    }
}
