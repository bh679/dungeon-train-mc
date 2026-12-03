package games.brennan.dungeontrain.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Locks down which post-process fluid marks {@link InertFluidSource} treats as no-ops. Every
 * "not inert" case is a neighbour the vanilla tick could flow into or be changed by.
 */
final class InertFluidSourceTest {

    private static final BlockPos POS = new BlockPos(0, 64, 0);
    private static final BlockState WATER = Blocks.WATER.defaultBlockState();
    private static final BlockState LAVA = Blocks.LAVA.defaultBlockState();
    private static final BlockState STONE = Blocks.STONE.defaultBlockState();
    private static final Direction[] SIDES = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    /** A world of one block type, with per-position overrides. Unset positions read as air. */
    private static final class FakeLevel implements BlockGetter {
        private final Map<BlockPos, BlockState> blocks = new HashMap<>();

        FakeLevel set(BlockPos pos, BlockState state) {
            blocks.put(pos.immutable(), state);
            return this;
        }

        @Override
        public @Nullable BlockEntity getBlockEntity(BlockPos pos) {
            return null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return getBlockState(pos).getFluidState();
        }

        @Override
        public int getHeight() {
            return 384;
        }

        @Override
        public int getMinBuildHeight() {
            return -64;
        }
    }

    /** {@code centre} with {@code below} under it and {@code side} on all four sides. */
    private static FakeLevel cell(BlockState centre, BlockState below, BlockState side) {
        FakeLevel level = new FakeLevel().set(POS, centre).set(POS.below(), below);
        for (Direction d : SIDES) {
            level.set(POS.relative(d), side);
        }
        return level;
    }

    private static boolean inert(FakeLevel level) {
        return InertFluidSource.isInert(level, POS, level.getBlockState(POS).getFluidState());
    }

    @Test
    @DisplayName("ocean interior: water source walled in by water sources is inert")
    void oceanInterior() {
        assertTrue(inert(cell(WATER, WATER, WATER)));
    }

    @Test
    @DisplayName("source on a stone floor, among sources, is inert")
    void onStoneFloor() {
        assertTrue(inert(cell(WATER, STONE, WATER)));
    }

    @Test
    @DisplayName("source in a stone pocket is inert")
    void stonePocket() {
        assertTrue(inert(cell(WATER, STONE, STONE)));
    }

    @Test
    @DisplayName("lava lake interior is inert")
    void lavaInterior() {
        assertTrue(inert(cell(LAVA, LAVA, LAVA)));
    }

    @Test
    @DisplayName("air below: the source falls, not inert")
    void airBelow() {
        assertFalse(inert(cell(WATER, Blocks.AIR.defaultBlockState(), WATER)));
    }

    @Test
    @DisplayName("air on one side: the source spreads, not inert")
    void airBeside() {
        FakeLevel level = cell(WATER, STONE, WATER).set(POS.east(), Blocks.AIR.defaultBlockState());
        assertFalse(inert(level));
    }

    @Test
    @DisplayName("flowing water beside: it can be refilled, not inert")
    void flowingBeside() {
        BlockState flowing = Fluids.FLOWING_WATER.getFlowing(7, false).createLegacyBlock();
        assertFalse(inert(cell(WATER, STONE, WATER).set(POS.north(), flowing)));
    }

    @Test
    @DisplayName("lava beside water: a different fluid, not inert")
    void lavaBesideWater() {
        assertFalse(inert(cell(WATER, STONE, WATER).set(POS.south(), LAVA)));
    }

    @Test
    @DisplayName("kelp beside: holds a water source itself, so it walls like water")
    void kelpBeside() {
        assertTrue(inert(cell(WATER, STONE, WATER).set(POS.west(), Blocks.KELP.defaultBlockState())));
    }

    @Test
    @DisplayName("dry slab beside: water can waterlog it, not inert")
    void drySlabBeside() {
        assertFalse(inert(cell(WATER, STONE, WATER).set(POS.west(), Blocks.OAK_SLAB.defaultBlockState())));
    }

    @Test
    @DisplayName("dry slab below: water can waterlog it, not inert")
    void drySlabBelow() {
        assertFalse(inert(cell(WATER, Blocks.OAK_SLAB.defaultBlockState(), WATER)));
    }

    @Test
    @DisplayName("a flowing (non-source) state is never inert")
    void flowingCentre() {
        BlockState flowing = Fluids.FLOWING_WATER.getFlowing(7, false).createLegacyBlock();
        assertFalse(inert(cell(flowing, WATER, WATER)));
    }
    @Test
    @DisplayName("waterlogged slab in an ocean is inert, like a water source")
    void waterloggedCentre() {
        BlockState slab = Blocks.OAK_SLAB.defaultBlockState().setValue(SlabBlock.WATERLOGGED, true);
        assertTrue(inert(cell(slab, WATER, WATER)));
    }

    @Test
    @DisplayName("lava below water: a different fluid, not inert")
    void lavaBelowWater() {
        assertFalse(inert(cell(WATER, LAVA, WATER)));
    }

    @Test
    @DisplayName("nothing below (out of the world reads as air): not inert")
    void voidBelow() {
        FakeLevel level = new FakeLevel().set(POS, WATER);
        for (Direction d : SIDES) {
            level.set(POS.relative(d), WATER);
        }
        assertFalse(inert(level));
    }

    @Test
    @DisplayName("sign, ladder and cobweb beside: no collision, so treated as open, not inert")
    void nonSolidNonHolders() {
        assertFalse(inert(cell(WATER, STONE, WATER).set(POS.east(), Blocks.OAK_SIGN.defaultBlockState())));
        assertFalse(inert(cell(WATER, STONE, WATER).set(POS.east(), Blocks.LADDER.defaultBlockState())));
        assertFalse(inert(cell(WATER, STONE, WATER).set(POS.east(), Blocks.COBWEB.defaultBlockState())));
    }

    @Test
    @DisplayName("bubble column beside holds a water source, so it walls like water")
    void bubbleColumnBeside() {
        assertTrue(inert(cell(WATER, STONE, WATER).set(POS.north(), Blocks.BUBBLE_COLUMN.defaultBlockState())));
    }

    @Test
    @DisplayName("magma block below is solid, so it walls")
    void magmaBelow() {
        assertTrue(inert(cell(WATER, Blocks.MAGMA_BLOCK.defaultBlockState(), WATER)));
    }

    @Test
    @DisplayName("only vanilla water and lava qualify: an empty fluid is never inert")
    void nonVanillaFluid() {
        FakeLevel level = cell(WATER, WATER, WATER);
        assertFalse(InertFluidSource.isInert(level, POS, Fluids.EMPTY.defaultFluidState()));
    }
}
