package games.brennan.dungeontrain.wind;

import net.minecraft.SharedConstants;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which blocks count as a tunnel's side: a carriage's solid fill does, its bars and trapdoors don't. */
final class TunnelFullBlockTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    @DisplayName("every kind of solid cargo counts, sinking blocks included")
    void solidFill() {
        for (Block b : new Block[]{Blocks.MOSS_BLOCK, Blocks.STONE, Blocks.SOUL_SAND, Blocks.SOUL_SOIL,
                Blocks.MAGMA_BLOCK, Blocks.PUMPKIN, Blocks.PACKED_MUD}) {
            assertTrue(TrainExposure.isFullBlock(b.defaultBlockState()), b.toString());
        }
    }

    @Test
    @DisplayName("bars, fences, trapdoors, carpet and air don't")
    void openSides() {
        for (Block b : new Block[]{Blocks.IRON_BARS, Blocks.OAK_FENCE, Blocks.OAK_TRAPDOOR, Blocks.STONE_SLAB,
                Blocks.MOSS_CARPET, Blocks.WATER, Blocks.AIR}) {
            assertFalse(TrainExposure.isFullBlock(b.defaultBlockState()), b.toString());
        }
    }
}
