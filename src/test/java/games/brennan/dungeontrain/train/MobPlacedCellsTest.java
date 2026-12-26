package games.brennan.dungeontrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests for {@link MobPlacedCells}: a mob's blocks never leave with a shared build. */
final class MobPlacedCellsTest {

    private static final BlockPos ORIGIN = new BlockPos(100, 60, 200);

    private static CompoundTag snapshot(String key, int[]... offsets) {
        ListTag cells = new ListTag();
        for (int[] p : offsets) {
            CompoundTag cell = new CompoundTag();
            cell.put("p", new IntArrayTag(p));
            cells.add(cell);
        }
        CompoundTag root = new CompoundTag();
        root.put(key, cells);
        root.put("del", new ListTag());
        return root;
    }

    private static MobPlacedCells marked() {
        MobPlacedCells cells = new MobPlacedCells();
        cells.add(ORIGIN.offset(1, 2, 3));
        return cells;
    }

    @Test
    @DisplayName("a full upload leaves the mob's cell out and keeps the rest")
    void fullCapture() {
        CompoundTag snap = snapshot("cells", new int[]{0, 0, 0}, new int[]{1, 2, 3});
        marked().stripFrom(snap, ORIGIN);
        ListTag cells = snap.getList("cells", 10);
        assertEquals(1, cells.size());
        assertArrayEquals(new int[]{0, 0, 0}, cells.getCompound(0).getIntArray("p"));
    }

    @Test
    @DisplayName("a delta sends the mob's cell as emptied")
    void delta() {
        CompoundTag snap = snapshot("set", new int[]{1, 2, 3});
        marked().stripFrom(snap, ORIGIN);
        assertEquals(0, snap.getList("set", 10).size());
        assertArrayEquals(new int[]{1, 2, 3}, snap.getList("del", 11).getIntArray(0));
    }

    @Test
    @DisplayName("a player's block in the same cell later uploads as usual")
    void markEnds() {
        MobPlacedCells cells = marked();
        cells.remove(ORIGIN.offset(1, 2, 3));
        CompoundTag snap = snapshot("cells", new int[]{1, 2, 3});
        cells.stripFrom(snap, ORIGIN);
        assertEquals(1, snap.getList("cells", 10).size());
    }
}
