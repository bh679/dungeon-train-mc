package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.BiFunction;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A variant cell holding a Respawn Obelisk stands the whole three-tall obelisk. BetterEnd's block
 * can't be registered in a unit test, so a stand-in plays it: lodestone is the "obelisk", and its
 * parts are told apart by the block each part maps to.
 */
class ObeliskVariantCellTest {

    private static final BlockPos CELL = new BlockPos(3, 1, 2);
    private static final MultiBlockVariants.Rotator AS_AUTHORED = VariantState::state;
    private static final List<BlockState> PARTS = List.of(
        Blocks.LODESTONE.defaultBlockState(),
        Blocks.CHISELED_STONE_BRICKS.defaultBlockState(),
        Blocks.CHISELED_DEEPSLATE.defaultBlockState());

    private Predicate<BlockState> savedObelisk;
    private BiFunction<BlockState, Integer, BlockState> savedPart;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @BeforeEach
    void standIn() {
        savedObelisk = MultiBlockVariants.obelisk;
        savedPart = MultiBlockVariants.obeliskPart;
        MultiBlockVariants.obelisk = PARTS::contains;
        MultiBlockVariants.obeliskPart = (state, part) -> PARTS.get(part);
    }

    @AfterEach
    void restore() {
        MultiBlockVariants.obelisk = savedObelisk;
        MultiBlockVariants.obeliskPart = savedPart;
    }

    private static List<MultiBlockVariants.Write> expand(List<VariantState> cell, VariantState picked) {
        return MultiBlockVariants.expand(cell, VariantSpan.NONE, picked, CELL, 1L, 0, AS_AUTHORED);
    }

    @Test
    @DisplayName("an obelisk pick stands bottom, middle and top, the spaces above cleared first")
    void obeliskPickStandsFullHeight() {
        VariantState obelisk = VariantState.of(PARTS.get(0));
        List<VariantState> cell = List.of(obelisk, VariantState.of(Blocks.STONE.defaultBlockState()));
        List<MultiBlockVariants.Write> writes = expand(cell, obelisk);

        assertEquals(5, writes.size());
        assertTrue(writes.get(0).isAir());
        assertEquals(CELL.above(1), writes.get(0).localPos());
        assertTrue(writes.get(1).isAir());
        assertEquals(CELL.above(2), writes.get(1).localPos());
        for (int i = 0; i < 3; i++) {
            MultiBlockVariants.Write w = writes.get(2 + i);
            assertEquals(CELL.above(i), w.localPos());
            assertEquals(PARTS.get(i), w.state());
            assertEquals(obelisk, w.entry());
        }
    }

    @Test
    @DisplayName("an authored middle or top part still stands the obelisk up from the cell")
    void anyAuthoredPartStandsFromTheCell() {
        VariantState top = VariantState.of(PARTS.get(2));
        List<MultiBlockVariants.Write> writes = expand(List.of(top), top);
        assertEquals(PARTS.get(0), writes.get(2).state());
        assertEquals(CELL, writes.get(2).localPos());
    }

    @Test
    @DisplayName("another block picked in an obelisk cell fills the cell and clears the spaces above")
    void otherPickClearsAbove() {
        VariantState stone = VariantState.of(Blocks.STONE.defaultBlockState());
        List<VariantState> cell = List.of(VariantState.of(PARTS.get(0)), stone);
        List<MultiBlockVariants.Write> writes = expand(cell, stone);

        assertEquals(3, writes.size());
        assertEquals(CELL, writes.get(0).localPos());
        assertEquals(Blocks.STONE.defaultBlockState(), writes.get(0).state());
        assertTrue(writes.get(1).isAir());
        assertTrue(writes.get(2).isAir());
    }

    @Test
    @DisplayName("the empty placeholder in an obelisk cell clears all three spaces")
    void emptyPickClearsAll() {
        VariantState empty = VariantState.of(CarriageVariantBlocks.emptyPlaceholder());
        List<VariantState> cell = List.of(VariantState.of(PARTS.get(0)), empty);
        List<MultiBlockVariants.Write> writes = expand(cell, empty);

        assertEquals(3, writes.size());
        assertTrue(writes.stream().allMatch(MultiBlockVariants.Write::isAir));
        assertEquals(CELL, writes.get(0).localPos());
    }

    @Test
    @DisplayName("a cell with no obelisk entry is unchanged: one write")
    void plainCellUnchanged() {
        VariantState stone = VariantState.of(Blocks.STONE.defaultBlockState());
        List<VariantState> cell = List.of(stone, VariantState.of(Blocks.DIRT.defaultBlockState()));
        assertFalse(MultiBlockVariants.cellHasObelisk(cell));
        assertEquals(1, expand(cell, stone).size());
    }
}
