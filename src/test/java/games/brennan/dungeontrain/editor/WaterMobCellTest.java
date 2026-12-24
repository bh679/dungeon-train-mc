package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertSame;

/** A fish's cell in a pond stays water; every other mob cell is blanked to air. */
final class WaterMobCellTest {

    private static final BlockPos CELL = new BlockPos(3, 4, 5);

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static BlockState source() {
        return Blocks.WATER.defaultBlockState();
    }

    private static Block cell(boolean waterAnimal, Map<BlockPos, BlockState> world) {
        BlockGetter level = new BlockGetter() {
            @Override public BlockEntity getBlockEntity(BlockPos pos) { return null; }
            @Override public BlockState getBlockState(BlockPos pos) {
                return world.getOrDefault(pos, Blocks.AIR.defaultBlockState());
            }
            @Override public FluidState getFluidState(BlockPos pos) { return getBlockState(pos).getFluidState(); }
            @Override public int getHeight() { return EmptyBlockGetter.INSTANCE.getHeight(); }
            @Override public int getMinBuildHeight() { return EmptyBlockGetter.INSTANCE.getMinBuildHeight(); }
        };
        return WaterMobCell.stateFor(level, CELL, waterAnimal).getBlock();
    }

    @Test
    @DisplayName("A fish in, beside or under full water gets water")
    void fishInWaterKeepsIt() {
        assertSame(Blocks.WATER, cell(true, Map.of(CELL, source())));
        assertSame(Blocks.WATER, cell(true, Map.of(CELL.above(), source())));
        assertSame(Blocks.WATER, cell(true, Map.of(CELL.north(), source())));
        assertSame(Blocks.WATER, cell(true, Map.of(CELL.south(), source())));
        assertSame(Blocks.WATER, cell(true, Map.of(CELL.east(), source())));
        assertSame(Blocks.WATER, cell(true, Map.of(CELL.west(), source())));
    }

    @Test
    @DisplayName("No water, water only below, flowing water or a waterlogged block leaves the cell air")
    void noWaterAddedWhereItWouldSpill() {
        BlockState flowing = source().setValue(LiquidBlock.LEVEL, 3);
        BlockState wetStair = Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.WATERLOGGED, true);
        assertSame(Blocks.AIR, cell(true, Map.of()));
        assertSame(Blocks.AIR, cell(true, Map.of(CELL.below(), source())));
        assertSame(Blocks.AIR, cell(true, Map.of(CELL, flowing, CELL.north(), flowing)));
        assertSame(Blocks.AIR, cell(true, Map.of(CELL.east(), wetStair)));
    }

    @Test
    @DisplayName("Any other mob still blanks its cell")
    void landMobStaysDry() {
        assertSame(Blocks.AIR, cell(false, Map.of(CELL, source(), CELL.north(), source())));
    }
}
