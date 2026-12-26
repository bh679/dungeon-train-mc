package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.train.CarriageBlockSnapshot;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What changed between two captures of one tribute room, in the delta shape
 * {@link CarriageBlockSnapshot#applyDeltaCells} folds back: {@code set} cells, {@code del} offsets, and
 * {@code ents} only when the entities differ. Pure.
 */
final class TributeRoomDelta {

    private TributeRoomDelta() {}

    static CompoundTag between(CompoundTag base, CompoundTag now) {
        Map<Cell, CompoundTag> before = byCell(base);
        Map<Cell, CompoundTag> after = byCell(now);
        ListTag set = new ListTag();
        after.forEach((cell, tag) -> {
            if (!tag.equals(before.get(cell))) set.add(tag.copy());
        });
        ListTag del = new ListTag();
        before.keySet().forEach(cell -> {
            if (!after.containsKey(cell)) del.add(new IntArrayTag(new int[]{cell.x(), cell.y(), cell.z()}));
        });
        CompoundTag out = new CompoundTag();
        out.put("set", set);
        out.put("del", del);
        ListTag entities = now.getList("ents", Tag.TAG_COMPOUND);
        if (!entities.equals(base.getList("ents", Tag.TAG_COMPOUND))) out.put("ents", entities.copy());
        return out;
    }

    static CompoundTag apply(CompoundTag base, CompoundTag delta) {
        return CarriageBlockSnapshot.applyDeltaCells(base, delta);
    }

    /** The delta that sets every block of {@code snapshot} and takes none out, with its entities. */
    static CompoundTag setting(CompoundTag snapshot) {
        CompoundTag out = new CompoundTag();
        out.put("set", snapshot.getList("cells", Tag.TAG_COMPOUND).copy());
        out.put("del", new ListTag());
        out.put("ents", snapshot.getList("ents", Tag.TAG_COMPOUND).copy());
        return out;
    }

    /** Whether applying {@code delta} to {@code snapshot} would change nothing. */
    static boolean holds(CompoundTag snapshot, CompoundTag delta) {
        Map<Cell, CompoundTag> cells = byCell(snapshot);
        for (Tag tag : delta.getList("set", Tag.TAG_COMPOUND)) {
            int[] p = ((CompoundTag) tag).getIntArray("p");
            if (p.length == 3 && !tag.equals(cells.get(new Cell(p[0], p[1], p[2])))) return false;
        }
        for (Tag tag : delta.getList("del", Tag.TAG_INT_ARRAY)) {
            int[] p = ((IntArrayTag) tag).getAsIntArray();
            if (p.length == 3 && cells.containsKey(new Cell(p[0], p[1], p[2]))) return false;
        }
        return !delta.contains("ents", Tag.TAG_LIST)
            || delta.getList("ents", Tag.TAG_COMPOUND).equals(snapshot.getList("ents", Tag.TAG_COMPOUND));
    }

    private record Cell(int x, int y, int z) {}

    private static Map<Cell, CompoundTag> byCell(CompoundTag snapshot) {
        Map<Cell, CompoundTag> out = new LinkedHashMap<>();
        ListTag cells = snapshot.getList("cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cells.size(); i++) {
            CompoundTag cell = cells.getCompound(i);
            int[] p = cell.getIntArray("p");
            if (p.length != 3) throw new IllegalArgumentException("room cell without a position: " + Arrays.toString(p));
            out.put(new Cell(p[0], p[1], p[2]), cell);
        }
        return out;
    }
}
