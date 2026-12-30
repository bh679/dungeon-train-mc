package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.block.PlaceholderShapes;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.PlaceholderCollision;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The editor's Liquid blocks setting ({@link EditorWaterBlocks}): ordinary liquids unless asked for. */
final class EditorWaterBlocksTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("Liquids are ordinary until the author changes the setting")
    void defaultsToOrdinaryLiquids() {
        assertEquals(PlaceholderCollision.AIR, ClientDisplayConfig.DEFAULT_WATER_BLOCK_COLLISION);
        assertEquals(PlaceholderCollision.AIR, ClientDisplayConfig.getWaterBlockCollision());
    }

    @Test
    @DisplayName("A liquid asked about outside a real level is never a block, so cached shapes stay vanilla")
    void neverABlockWithoutALevel() {
        for (Block liquid : List.of(Blocks.WATER, Blocks.LAVA)) {
            BlockState state = liquid.defaultBlockState();
            assertFalse(EditorWaterBlocks.isBlock(state, EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
            assertTrue(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty());
            assertTrue(state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty());
        }
    }

    @Test
    @DisplayName("Every liquid block counts, still or flowing, but not a waterlogged block")
    void coversEveryLiquid() {
        for (Block liquid : List.of(Blocks.WATER, Blocks.LAVA)) {
            assertTrue(VariantLiquids.isLiquid(liquid.defaultBlockState()));
            assertTrue(VariantLiquids.isLiquid(liquid.defaultBlockState().setValue(LiquidBlock.LEVEL, 3)));
        }
        assertFalse(VariantLiquids.isLiquid(
            Blocks.OAK_FENCE.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)));
        assertFalse(VariantLiquids.isLiquid(Blocks.STONE.defaultBlockState()));
    }

    @Test
    @DisplayName("Solid is a full cube, Air is nothing, Half solid depends on who is asking")
    void modeShapes() {
        CollisionContext nobody = CollisionContext.empty();
        assertEquals(Shapes.block(), PlaceholderShapes.collision(PlaceholderCollision.SOLID, BlockPos.ZERO, nobody));
        assertTrue(PlaceholderShapes.collision(PlaceholderCollision.AIR, BlockPos.ZERO, nobody).isEmpty());
        // The empty context answers "above" and "not sneaking", so it finds a floor.
        assertEquals(Shapes.block(), PlaceholderShapes.collision(PlaceholderCollision.HALF_SOLID, BlockPos.ZERO, nobody));
    }
}
