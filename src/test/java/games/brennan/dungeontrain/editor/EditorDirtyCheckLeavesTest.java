package games.brennan.dungeontrain.editor;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A stamped tree is not an edit.
 *
 * <p>Leaves set their own distance-to-log a few ticks after a stamp. The unsaved check read that as
 * the author's change, so an interior with a tree was "unsaved" seconds after it loaded.</p>
 */
final class EditorDirtyCheckLeavesTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("leaves whose distance the game recomputed still match the stamp")
    void recomputedDistanceMatches() {
        BlockState stamped = Blocks.BIRCH_LEAVES.defaultBlockState().setValue(BlockStateProperties.DISTANCE, 7);
        BlockState settled = stamped.setValue(BlockStateProperties.DISTANCE, 2);
        assertTrue(EditorDirtyCheck.sameForAuthor(stamped, settled));
        assertTrue(EditorDirtyCheck.sameForAuthor(stamped, stamped));
    }

    @Test
    @DisplayName("what an author can change on leaves, or any other block, still counts")
    void realEditsStillDiffer() {
        BlockState stamped = Blocks.BIRCH_LEAVES.defaultBlockState();
        assertFalse(EditorDirtyCheck.sameForAuthor(stamped, stamped.setValue(BlockStateProperties.PERSISTENT, true)));
        assertFalse(EditorDirtyCheck.sameForAuthor(stamped, Blocks.OAK_LEAVES.defaultBlockState()));
        assertFalse(EditorDirtyCheck.sameForAuthor(Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState()));
        assertFalse(EditorDirtyCheck.sameForAuthor(Blocks.OAK_STAIRS.defaultBlockState(),
            Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.WATERLOGGED, true)));
    }
}
