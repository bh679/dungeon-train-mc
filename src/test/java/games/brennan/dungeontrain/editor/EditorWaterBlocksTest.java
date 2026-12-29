package games.brennan.dungeontrain.editor;

import games.brennan.dungeontrain.block.PlaceholderShapes;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.config.PlaceholderCollision;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The editor's Water blocks setting ({@link EditorWaterBlocks}): ordinary water unless asked for. */
final class EditorWaterBlocksTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("Water is ordinary water until the author changes the setting")
    void defaultsToOrdinaryWater() {
        assertEquals(PlaceholderCollision.AIR, ClientDisplayConfig.DEFAULT_WATER_BLOCK_COLLISION);
        assertEquals(PlaceholderCollision.AIR, ClientDisplayConfig.getWaterBlockCollision());
    }

    @Test
    @DisplayName("Water asked about outside a real level is never a block, so cached shapes stay vanilla")
    void neverABlockWithoutALevel() {
        assertFalse(EditorWaterBlocks.isBlock(Blocks.WATER.defaultBlockState(), EmptyBlockGetter.INSTANCE, BlockPos.ZERO));
        assertTrue(Blocks.WATER.defaultBlockState().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty());
        assertTrue(Blocks.WATER.defaultBlockState().getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty());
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
