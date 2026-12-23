package games.brennan.dungeontrain.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which blocks a player used are remembered, and which chunks are written for them. */
class WorldStorageSaveTest {

    private static final BlockPos POS = new BlockPos(8, 64, 8);

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @Test
    void aBlockInsideAChunkNeedsOnlyThatChunk() {
        assertEquals(Set.of(new ChunkPos(0, 0)),
            WorldStorageSave.chunksOf(List.of(new BlockPos(8, 64, 8), new BlockPos(3, 70, 9))));
    }

    @Test
    void atAnEdgeADoubleChestsOtherHalfIsCovered() {
        assertEquals(Set.of(new ChunkPos(0, 0), new ChunkPos(1, 0)),
            WorldStorageSave.chunksOf(List.of(new BlockPos(15, 64, 8))));
    }

    @Test
    void plainBlocksAreNotRemembered() {
        for (Block block : List.of(Blocks.STONE, Blocks.DIRT, Blocks.OAK_PLANKS)) {
            assertEquals(Set.of(), placed(block), "placed " + block);
            assertEquals(Set.of(), broken(block), "broken " + block);
        }
    }

    @Test
    void storageBlocksAreRemembered() {
        Set<GlobalPos> here = Set.of(GlobalPos.of(Level.OVERWORLD, POS));
        for (Block block : List.of(Blocks.CHEST, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.HOPPER)) {
            assertEquals(here, placed(block), "placed " + block);
            assertEquals(here, broken(block), "broken " + block);
        }
    }

    /** As the game does it: the place event comes once the block is there. */
    private static Set<GlobalPos> placed(Block block) {
        FakeLevel level = new FakeLevel();
        level.set(POS, block);
        return remembered(level);
    }

    /** As the game does it: the break event comes before the block goes. */
    private static Set<GlobalPos> broken(Block block) {
        FakeLevel level = new FakeLevel();
        level.set(POS, block);
        Set<GlobalPos> used = remembered(level);
        level.set(POS, Blocks.AIR);
        return used;
    }

    private static Set<GlobalPos> remembered(BlockGetter level) {
        Set<GlobalPos> used = new HashSet<>();
        WorldStorageSave.track(used, level, Level.OVERWORLD, POS);
        return used;
    }

    /** Blocks and their block entities, made the way a chunk makes them. */
    private static final class FakeLevel implements BlockGetter {
        private final Map<BlockPos, BlockState> states = new HashMap<>();
        private final Map<BlockPos, BlockEntity> entities = new HashMap<>();

        void set(BlockPos pos, Block block) {
            BlockState state = block.defaultBlockState();
            states.put(pos, state);
            entities.remove(pos);
            if (block instanceof EntityBlock maker) entities.put(pos, maker.newBlockEntity(pos, state));
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return entities.get(pos);
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return states.getOrDefault(pos, Blocks.AIR.defaultBlockState());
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
}
