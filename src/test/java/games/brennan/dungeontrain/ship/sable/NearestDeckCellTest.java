package games.brennan.dungeontrain.ship.sable;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NearestDeckCellTest {

    private static final BlockPos TARGET = new BlockPos(20481013, 127, 20534280);

    private static BlockPos beside(Map<BlockPos, Double> tops) {
        return NearestDeckCell.beside(TARGET, pos -> tops.getOrDefault(pos, 0.0));
    }

    @Test
    void deckOnEitherSideIsPicked() {
        assertEquals(TARGET.east(), beside(Map.of(TARGET.east().below(), 1.0)));
        assertEquals(TARGET.west(), beside(Map.of(TARGET.west().below(), 1.0)));
        assertEquals(TARGET.north(), beside(Map.of(TARGET.north().below(), 1.0)));
        assertEquals(TARGET.south(), beside(Map.of(TARGET.south().below(), 1.0)));
    }

    @Test
    void sideBeatsCornerAndCornerAloneIsPicked() {
        BlockPos corner = TARGET.west().north();
        assertEquals(corner, beside(Map.of(corner.below(), 1.0)));
        assertEquals(TARGET.south(), beside(Map.of(corner.below(), 1.0, TARGET.south().below(), 1.0)));
    }

    @Test
    void jumpingTargetFindsTheDeckBelow() {
        BlockPos cell = TARGET.east().below(2);
        assertEquals(cell, beside(Map.of(cell.below(), 1.0)));
    }

    @Test
    void deckTooFarBelowIsLeftAlone() {
        BlockPos cell = TARGET.east().below(NearestDeckCell.MAX_DROP + 1);
        assertEquals(TARGET, beside(Map.of(cell.below(), 1.0)));
    }

    @Test
    void blockedCellIsSkipped() {
        assertEquals(TARGET.south(), beside(Map.of(
                TARGET.east().below(), 1.0, TARGET.east(), 1.0, TARGET.east().above(), 1.0,
                TARGET.west().below(), 1.0, TARGET.west().above(), 1.0,
                TARGET.south().below(), 1.0)));
    }

    @Test
    void slabDeckHoldsAMobInItsOwnCell() {
        assertEquals(TARGET.east(), beside(Map.of(TARGET.east(), 0.5)));
    }

    @Test
    void noFloorOrUnloadedKeepsTheTarget() {
        assertEquals(TARGET, beside(Map.of()));
        assertEquals(TARGET, NearestDeckCell.beside(TARGET, pos -> NearestDeckCell.UNKNOWN));
    }

    @Test
    void onlyAnEmptyColumnCounts() {
        assertTrue(NearestDeckCell.emptyToBottom(TARGET, -64, pos -> true));
        assertFalse(NearestDeckCell.emptyToBottom(TARGET, -64, pos -> !pos.equals(TARGET.below())));
        assertFalse(NearestDeckCell.emptyToBottom(TARGET, -64, pos -> pos.getY() != -64));
        assertFalse(NearestDeckCell.emptyToBottom(TARGET, -64, pos -> !pos.equals(TARGET)));
    }
}
