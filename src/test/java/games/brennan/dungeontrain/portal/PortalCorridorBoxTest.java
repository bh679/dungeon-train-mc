package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The box cleared before a corridor is laid is exactly the corridor: a cell short leaves a block of
 * the old copy behind, a cell over eats the room or the plug beside it.
 */
class PortalCorridorBoxTest {

    private static final BlockPos ORIGIN = new BlockPos(-37, -62, 5);

    @Test
    void coversTheCorridorAndNothingElse() {
        for (PortalCorridorKind kind : PortalCorridorKind.values()) {
            CarriageDims dims = CarriageDims.DEFAULT;
            BoundingBox box = PortalCarriageBuilder.corridorBox(ORIGIN, dims, kind);

            assertEquals(ORIGIN, new BlockPos(box.minX(), box.minY(), box.minZ()), kind + " min corner");
            assertEquals(PortalCorridorSize.corridorLength(dims, kind), box.getXSpan(), kind + " length");
            assertEquals(dims.height(), box.getYSpan(), kind + " height");
            assertEquals(dims.width(), box.getZSpan(), kind + " width");
        }
    }
}
