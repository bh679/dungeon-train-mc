package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Ground cover (leaf litter, pink petals, wildflowers) on the default RANDOM
 * rotation rolls its facing at spawn; every other block keeps the facing it
 * was captured with. Pink petals stand in for all three here: leaf litter and
 * wildflowers are VanillaBackport blocks, absent from a vanilla bootstrap.
 */
final class GroundCoverFacingTest {

    private static final long SEED = 0x5EEDL;
    private static final int INDEX = 4;
    private static final int NO_LOCK = 0;
    private static final int GRID = 30;
    private static final int FLOWERS = 3;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static BlockState petals() {
        return Blocks.PINK_PETALS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
            .setValue(BlockStateProperties.FLOWER_AMOUNT, FLOWERS);
    }

    private static Direction facing(BlockState state) {
        return state.getValue(BlockStateProperties.HORIZONTAL_FACING);
    }

    private static Set<Direction> facingsAcrossGrid(BlockState base, VariantRotation rot, int lockId) {
        Set<Direction> seen = EnumSet.noneOf(Direction.class);
        for (int x = 0; x < GRID; x++) {
            for (int z = 0; z < GRID; z++) {
                BlockState out = RotationApplier.apply(base, rot, VariantHalf.NONE,
                    new BlockPos(x, 0, z), SEED, INDEX, lockId);
                seen.add(facing(out));
            }
        }
        return seen;
    }

    @Test
    @DisplayName("Pink petals are ground cover; stairs and stone are not")
    void identifiesGroundCover() {
        assertTrue(GroundCoverFacing.rollsOnRandom(petals()));
        assertFalse(GroundCoverFacing.rollsOnRandom(Blocks.OAK_STAIRS.defaultBlockState()));
        assertFalse(GroundCoverFacing.rollsOnRandom(Blocks.STONE.defaultBlockState()));
        assertFalse(GroundCoverFacing.rollsOnRandom(null));
    }

    @Test
    @DisplayName("RANDOM petals face all four ways across positions, flower count kept")
    void random_petalsRollAllFourFacings() {
        Set<Direction> seen = facingsAcrossGrid(petals(), VariantRotation.NONE, NO_LOCK);
        assertEquals(EnumSet.of(Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST), seen);

        BlockState out = RotationApplier.apply(petals(), VariantRotation.NONE, VariantHalf.NONE,
            new BlockPos(3, 0, 7), SEED, INDEX, NO_LOCK);
        assertEquals(FLOWERS, out.getValue(BlockStateProperties.FLOWER_AMOUNT));
    }

    @Test
    @DisplayName("RANDOM petals: same seed and cell give the same facing")
    void random_petalsAreDeterministic() {
        BlockPos pos = new BlockPos(5, 0, 9);
        BlockState first = RotationApplier.apply(petals(), VariantRotation.NONE, VariantHalf.NONE,
            pos, SEED, INDEX, NO_LOCK);
        BlockState second = RotationApplier.apply(petals(), VariantRotation.NONE, VariantHalf.NONE,
            pos, SEED, INDEX, NO_LOCK);
        assertEquals(first, second);
    }

    @Test
    @DisplayName("LOCK petals stay on the locked facing")
    void lock_petalsStayLocked() {
        Set<Direction> seen = facingsAcrossGrid(petals(), VariantRotation.lock(Direction.EAST), NO_LOCK);
        assertEquals(EnumSet.of(Direction.EAST), seen);
    }

    @Test
    @DisplayName("OPTIONS petals stay within the chosen facings")
    void options_petalsStayInSet() {
        EnumSet<Direction> chosen = EnumSet.of(Direction.NORTH, Direction.SOUTH);
        Set<Direction> seen = facingsAcrossGrid(petals(),
            VariantRotation.options(VariantRotation.maskOf(chosen)), NO_LOCK);
        assertEquals(chosen, seen);
    }

    @Test
    @DisplayName("A lock group's RANDOM petals share one facing")
    void random_lockGroupSharesFacing() {
        Set<Direction> seen = facingsAcrossGrid(petals(), VariantRotation.NONE, 3);
        assertEquals(1, seen.size());
    }

    @Test
    @DisplayName("RANDOM stairs keep their captured facing")
    void random_stairsKeepCapturedFacing() {
        BlockState stair = Blocks.OAK_STAIRS.defaultBlockState()
            .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST)
            .setValue(BlockStateProperties.HALF, Half.BOTTOM);
        Set<Direction> seen = facingsAcrossGrid(stair, VariantRotation.NONE, NO_LOCK);
        assertEquals(EnumSet.of(Direction.EAST), seen);
    }
}
