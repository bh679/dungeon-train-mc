package games.brennan.dungeontrain.worldgen.feature;

import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.function.IntPredicate;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Coverage for {@link NetherRockCover} — which crossfade columns face the Nether core, and which blocks
 * count as overworld rock to repaint. Block-tag membership is not bound in unit tests, so only the
 * explicitly-listed blocks and the exclusions are pinned here.
 */
final class NetherRockCoverTest {

    /** Core occupies X in [1000, 2000). */
    private static final IntPredicate CORE = x -> x >= 1000 && x < 2000;

    @Test
    @DisplayName("isCoreWall: true within WALL_DEPTH of either core edge, false further out")
    void coreWall() {
        int d = NetherRockCover.WALL_DEPTH;
        assertTrue(NetherRockCover.isCoreWall(CORE, 999));
        assertTrue(NetherRockCover.isCoreWall(CORE, 1000 - d));
        assertFalse(NetherRockCover.isCoreWall(CORE, 1000 - d - 1));
        assertTrue(NetherRockCover.isCoreWall(CORE, 2000));
        assertTrue(NetherRockCover.isCoreWall(CORE, 1999 + d));
        assertFalse(NetherRockCover.isCoreWall(CORE, 2000 + d));
    }

    @Test
    @DisplayName("isOverworldRock: repaints ground blocks, never air, fluids, bedrock or Nether blocks")
    void overworldRock() {
        assertTrue(NetherRockCover.isOverworldRock(Blocks.GRAVEL.defaultBlockState()));
        assertTrue(NetherRockCover.isOverworldRock(Blocks.CALCITE.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.AIR.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.WATER.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.LAVA.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.BEDROCK.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.NETHERRACK.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.NETHER_GOLD_ORE.defaultBlockState()));
        assertFalse(NetherRockCover.isOverworldRock(Blocks.STONE_BRICKS.defaultBlockState()));
    }

    @Test
    @DisplayName("isNearCore: true within CORE_DRY_MARGIN of either core edge or inside it, false further out")
    void nearCore() {
        int m = NetherRockCover.CORE_DRY_MARGIN;
        assertTrue(NetherRockCover.isNearCore(CORE, 1500, m), "inside the core");
        assertTrue(NetherRockCover.isNearCore(CORE, 1000 - m, m));
        assertFalse(NetherRockCover.isNearCore(CORE, 1000 - m - 1, m));
        assertTrue(NetherRockCover.isNearCore(CORE, 1999 + m, m));
        assertFalse(NetherRockCover.isNearCore(CORE, 2000 + m, m));
        // A core as narrow as WALL_DEPTH, sitting between the margin's ends, is still found by the probes.
        int w = NetherRockCover.WALL_DEPTH;
        java.util.function.IntPredicate narrow = x -> x >= 100 && x < 100 + w;
        for (int wx = 100 - m; wx < 100 + w + m; wx++) {
            assertTrue(NetherRockCover.isNearCore(narrow, wx, m), "wx=" + wx);
        }
    }

    @Test
    @DisplayName("isCoverable: overworld rock and water (still or flowing), never air, lava or Nether blocks")
    void coverable() {
        assertTrue(NetherRockCover.isCoverable(Blocks.GRAVEL.defaultBlockState()));
        assertTrue(NetherRockCover.isCoverable(Blocks.WATER.defaultBlockState()));
        assertTrue(NetherRockCover.isCoverable(Blocks.WATER.defaultBlockState()
                .setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, 3)));
        assertFalse(NetherRockCover.isCoverable(Blocks.AIR.defaultBlockState()));
        assertFalse(NetherRockCover.isCoverable(Blocks.LAVA.defaultBlockState()));
        assertFalse(NetherRockCover.isCoverable(Blocks.NETHERRACK.defaultBlockState()));
    }
}
