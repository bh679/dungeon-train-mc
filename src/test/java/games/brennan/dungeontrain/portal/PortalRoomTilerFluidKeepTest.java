package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.portal.PortalRoomTiling.Tile;
import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Which liquids a new copy may plug with deepslate.
 *
 * <p>The bug this guards: a copy plugs the liquid in the one-block skin around its box, and that skin
 * is the edge column of the copy next door, so water authored on a repeating room's edge turned to
 * deepslate in every copy that got a neighbour.</p>
 */
class PortalRoomTilerFluidKeepTest {

    private static final BlockPos BASE = new BlockPos(3019, -62, -5);
    private static final Vec3i SIZE = PortalRoomLayout.builtInSize(CarriageDims.DEFAULT);

    private static Predicate<BlockPos> keep(String settings, PortalRoomTiling tiling) {
        return PortalRoomTiler.keepStandingCopies(new PortalStructure(
            BASE, "default", SIZE, PortalRoomSettings.parse(settings), tiling), BASE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"endless_repetition/exact", "endless_repetition/dynamic",
        "endless_open/exact", "endless_open/dynamic"})
    @DisplayName("Every edge and corner cell of a standing copy keeps its water, over all its rows")
    void standingCopyKeepsItsEdges(String settings) {
        // A copy at (-2, -1) too: the grid has to divide the right way on the negative side.
        Tile behind = new Tile(-2, -1);
        Predicate<BlockPos> keep = keep(settings, PortalRoomTiling.base().with(behind));
        for (Tile tile : new Tile[] {Tile.BASE, behind}) {
            BlockPos origin = BASE.offset(tile.x() * SIZE.getX(), 0, tile.z() * SIZE.getZ());
            for (int x : new int[] {0, SIZE.getX() - 1}) {
                for (int z : new int[] {0, SIZE.getZ() - 1}) {
                    for (int y = 0; y < SIZE.getY(); y++) {
                        assertTrue(keep.test(origin.offset(x, y, z)), tile + " cell " + x + "," + y + "," + z);
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("Liquid beside an empty slot, under the floor or over the roof is still plugged")
    void naturalLiquidIsStillPlugged() {
        Predicate<BlockPos> keep = keep("endless_repetition/exact", PortalRoomTiling.base());
        assertFalse(keep.test(BASE.offset(-1, 1, 1)));
        assertFalse(keep.test(BASE.offset(SIZE.getX(), 1, 1)));
        assertFalse(keep.test(BASE.offset(1, 1, -1)));
        assertFalse(keep.test(BASE.offset(1, 1, SIZE.getZ())));
        assertFalse(keep.test(BASE.offset(1, -1, 1)));
        assertFalse(keep.test(BASE.offset(1, SIZE.getY(), 1)));
    }
}
