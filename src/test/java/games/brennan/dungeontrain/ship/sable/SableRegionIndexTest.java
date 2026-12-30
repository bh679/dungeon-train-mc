package games.brennan.dungeontrain.ship.sable;

import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SableRegionIndexTest {

    @TempDir
    Path folder;

    @Test
    @DisplayName("only files longer than the header may hold data")
    void sizesDecide() throws IOException {
        file("r.0.0.slvlr", 0);
        file("r.1.0.slvlr", 4096);
        file("r.2.0.slvlr", 4097);
        SableRegionIndex index = SableRegionIndex.open(folder, true);

        assertFalse(index.mayHoldData(0, 0));
        assertFalse(index.mayHoldData(1, 0));
        assertTrue(index.mayHoldData(2, 0));
        assertFalse(index.mayHoldData(3, 0), "no file at all");
    }

    @Test
    @DisplayName("negative regions are told apart from positive ones")
    void negativeRegions() throws IOException {
        file("r.-1.-8.slvlr", 8192);
        SableRegionIndex index = SableRegionIndex.open(folder, true);

        assertTrue(index.mayHoldData(-1, -8));
        assertFalse(index.mayHoldData(1, 8));
        assertFalse(index.mayHoldData(-8, -1));
    }

    @Test
    @DisplayName("storage files and strangers in the folder are ignored")
    void otherFilesAreIgnored() throws IOException {
        file("r.0.0.0.slvls", 8192);
        file("copy of r.0.0.slvlr", 8192);
        SableRegionIndex index = SableRegionIndex.open(folder, true);

        assertFalse(index.mayHoldData(0, 0));
    }

    @Test
    @DisplayName("pruned empty, then opened by a save: the region may hold data again")
    void openAfterPrune() throws IOException {
        file("r.2.3.slvlr", 8192);
        SableRegionIndex index = SableRegionIndex.open(folder, true);

        index.onEmpty(ChunkPos.asLong(2, 3));
        assertFalse(index.mayHoldData(2, 3));
        index.onOpened(2, 3);
        assertTrue(index.mayHoldData(2, 3));
    }

    @Test
    @DisplayName("a missing folder holds nothing; a folder that cannot be listed may hold anything")
    void failedListing() throws IOException {
        assertFalse(SableRegionIndex.open(folder.resolve("missing"), true).mayHoldData(0, 0));

        file("notAFolder", 1);
        SableRegionIndex unknown = SableRegionIndex.open(folder.resolve("notAFolder"), true);
        assertTrue(unknown.mayHoldData(0, 0));
        unknown.onEmpty(ChunkPos.asLong(0, 0));
        assertTrue(unknown.mayHoldData(0, 0));
    }

    @Test
    @DisplayName("switched off, every region may hold data")
    void switchedOff() {
        SableRegionIndex off = SableRegionIndex.open(folder, false);
        off.onEmpty(ChunkPos.asLong(0, 0));
        assertTrue(off.mayHoldData(0, 0));
    }

    private void file(String name, int bytes) throws IOException {
        Files.write(folder.resolve(name), new byte[bytes]);
    }
}
