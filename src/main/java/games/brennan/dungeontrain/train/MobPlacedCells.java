package games.brennan.dungeontrain.train;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The cells of one shared build holding a block a mob put there ({@code combat.MobBuildGoal}). They are not part
 * of the build, so every upload reads them as the empty cells they were: mobs only build into air on a shared
 * build. Cells are in the owner's own position space. A mark ends when the block there changes.
 */
public final class MobPlacedCells {

    private final Set<BlockPos> cells = ConcurrentHashMap.newKeySet();

    public void add(BlockPos cell) {
        cells.add(cell.immutable());
    }

    /** Whether {@code cell} was marked. */
    public boolean remove(BlockPos cell) {
        return !cells.isEmpty() && cells.remove(cell);
    }

    /**
     * Take these cells out of a freshly captured snapshot: gone from a full capture, and sent as emptied in a
     * delta (what stood there before the mob's block may still be on the relay). {@code origin} is where the
     * snapshot's offsets start, in this set's position space.
     */
    public void stripFrom(CompoundTag snapshot, BlockPos origin) {
        if (cells.isEmpty()) return;
        strip(snapshot.getList("cells", Tag.TAG_COMPOUND), origin, null);
        strip(snapshot.getList("set", Tag.TAG_COMPOUND), origin, snapshot.getList("del", Tag.TAG_INT_ARRAY));
    }

    private void strip(ListTag placed, BlockPos origin, ListTag emptied) {
        placed.removeIf(tag -> {
            int[] p = ((CompoundTag) tag).getIntArray("p");
            if (p.length != 3 || !cells.contains(origin.offset(p[0], p[1], p[2]))) return false;
            if (emptied != null) emptied.add(new IntArrayTag(p));
            return true;
        });
    }
}
