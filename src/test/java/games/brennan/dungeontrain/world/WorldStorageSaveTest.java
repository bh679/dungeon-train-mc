package games.brennan.dungeontrain.world;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Which chunks are written for the storage blocks a player used. */
class WorldStorageSaveTest {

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
}
