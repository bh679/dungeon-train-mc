package games.brennan.dungeontrain.world;

import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.Bootstrap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which blocks a player used are remembered, and which chunks are written for them. */
class WorldStorageSaveTest {

    private static final BlockPos POS = new BlockPos(8, 64, 8);
    private static final Set<GlobalPos> HERE = Set.of(GlobalPos.of(Level.OVERWORLD, POS));

    @BeforeAll
    static void bootstrapMinecraft() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    @AfterEach
    void forget() {
        WorldStorageSave.onServerStopped(null);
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

    /** On purpose: the block and its item must reach disk together. */
    @Test
    void plainBlocksAreRemembered() throws Exception {
        for (Block block : List.of(Blocks.STONE, Blocks.OAK_PLANKS, Blocks.EMERALD_BLOCK, Blocks.NETHERITE_BLOCK)) {
            assertEquals(HERE, broken(block), "broken " + block);
            assertEquals(HERE, placed(block), "placed " + block);
        }
    }

    @Test
    void storageBlocksAreRemembered() throws Exception {
        for (Block block : List.of(Blocks.CHEST, Blocks.BARREL, Blocks.SHULKER_BOX, Blocks.HOPPER)) {
            assertEquals(HERE, broken(block), "broken " + block);
            assertEquals(HERE, placed(block), "placed " + block);
        }
    }

    /** Its screen can still change it, with no click to mark it again. */
    @Test
    void aBlockWhoseScreenIsStillOpenStaysDueAfterASave() {
        UUID player = UUID.randomUUID();
        GlobalPos chest = GlobalPos.of(Level.OVERWORLD, POS);
        WorldStorageSave.clicked(player, chest);

        WorldStorageSave.written(WorldStorageSave.tracked(), Set.of(player));
        assertEquals(Set.of(chest), WorldStorageSave.tracked(), "after the first save");
        WorldStorageSave.written(WorldStorageSave.tracked(), Set.of(player));
        assertEquals(Set.of(chest), WorldStorageSave.tracked(), "after the second save");
    }

    @Test
    void aBlockWhoseScreenIsClosedIsForgottenByASave() {
        UUID player = UUID.randomUUID();
        WorldStorageSave.clicked(player, GlobalPos.of(Level.OVERWORLD, POS));

        WorldStorageSave.written(WorldStorageSave.tracked(), Set.of());
        assertEquals(Set.of(), WorldStorageSave.tracked());
    }

    @Test
    void onlyTheOpenScreensBlockStaysDue() {
        UUID closed = UUID.randomUUID(), open = UUID.randomUUID();
        GlobalPos theirs = GlobalPos.of(Level.OVERWORLD, new BlockPos(40, 64, 8));
        WorldStorageSave.clicked(closed, GlobalPos.of(Level.OVERWORLD, POS));
        WorldStorageSave.clicked(open, theirs);

        WorldStorageSave.written(WorldStorageSave.tracked(), Set.of(open));
        assertEquals(Set.of(theirs), WorldStorageSave.tracked());
    }

    /** A player with a screen open who never clicked a block has nothing to keep. */
    @Test
    void anOpenScreenWithNoClickedBlockKeepsNothing() {
        WorldStorageSave.written(Set.of(), Set.of(UUID.randomUUID()));
        assertEquals(Set.of(), WorldStorageSave.tracked());
    }

    @Test
    void onlyAChunkThatHadSomethingToWriteCanFail() {
        assertTrue(WorldStorageSave.failed(true, false), "had changes, not written");
        assertFalse(WorldStorageSave.failed(false, false), "nothing to write");
        assertFalse(WorldStorageSave.failed(true, true), "written");
    }

    /** As the game does it: the break event comes before the block goes. */
    private static Set<GlobalPos> broken(Block block) throws Exception {
        WorldStorageSave.onServerStopped(null);
        OneBlockLevel level = OneBlockLevel.make(block);
        WorldStorageSave.onBroken(new BlockEvent.BreakEvent(level, POS, level.state, shell(ServerPlayer.class)));
        return WorldStorageSave.tracked();
    }

    /** As the game does it: the snapshot is of what was there, the event comes once the block is. */
    private static Set<GlobalPos> placed(Block block) throws Exception {
        WorldStorageSave.onServerStopped(null);
        OneBlockLevel level = OneBlockLevel.make(Blocks.AIR);
        BlockSnapshot before = BlockSnapshot.create(Level.OVERWORLD, level, POS);
        level.set(block);
        WorldStorageSave.onPlaced(new BlockEvent.EntityPlaceEvent(before, Blocks.STONE.defaultBlockState(), shell(ServerPlayer.class)));
        return WorldStorageSave.tracked();
    }

    private static <T> T shell(Class<T> type) throws Exception {
        Field f = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
        f.setAccessible(true);
        return type.cast(((sun.misc.Unsafe) f.get(null)).allocateInstance(type));
    }

    /** A server level that is one block, made without running a constructor. */
    private static final class OneBlockLevel extends ServerLevel {
        private BlockState state;
        private BlockEntity entity;

        private OneBlockLevel() {
            super(null, null, null, null, null, null, null, false, 0L, null, false, null);
        }

        static OneBlockLevel make(Block block) throws Exception {
            OneBlockLevel level = shell(OneBlockLevel.class);
            Field dimension = Level.class.getDeclaredField("dimension");
            dimension.setAccessible(true);
            dimension.set(level, Level.OVERWORLD);
            level.set(block);
            return level;
        }

        void set(Block block) {
            state = block.defaultBlockState();
            entity = block instanceof EntityBlock maker ? maker.newBlockEntity(POS, state) : null;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            return state;
        }

        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return entity;
        }
    }
}
