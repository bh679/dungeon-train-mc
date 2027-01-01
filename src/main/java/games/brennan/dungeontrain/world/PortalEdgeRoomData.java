package games.brennan.dungeontrain.world;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The rooms standing across the sunk band's edge, kept with the world. A pair's own record ends with the
 * session but its blocks are saved, so after a reload nothing else knows there is a room there to hide.
 * See {@code event.PortalEdgeRoomSync}.
 */
public final class PortalEdgeRoomData extends SavedData {

    private static final String NAME = "dungeontrain_portal_edge_rooms";
    private static final String TAG_ROOMS = "rooms";
    private static final String TAG_ORIGIN = "origin";
    private static final String TAG_BOX = "box";
    private static final int BOX_INTS = 6;

    /** Structure origin to everything the structure wrote or swept. Replaced whole, never changed. */
    private Map<BlockPos, BoundingBox> rooms = Map.of();

    public static PortalEdgeRoomData get(ServerLevel overworld) {
        return overworld.getDataStorage().computeIfAbsent(
            new SavedData.Factory<>(PortalEdgeRoomData::new, (tag, registries) -> load(tag)), NAME);
    }

    public List<BoundingBox> rooms() {
        return List.copyOf(rooms.values());
    }

    /** The structure at {@code origin} now fills {@code box}. */
    public void put(BlockPos origin, BoundingBox box) {
        if (box.equals(rooms.get(origin))) return;
        Map<BlockPos, BoundingBox> next = new LinkedHashMap<>(rooms);
        next.put(origin.immutable(), box);
        replace(next);
    }

    /** The structure at {@code origin} is gone, or no longer stands across the edge. */
    public void remove(BlockPos origin) {
        if (!rooms.containsKey(origin)) return;
        Map<BlockPos, BoundingBox> next = new LinkedHashMap<>(rooms);
        next.remove(origin);
        replace(next);
    }

    private void replace(Map<BlockPos, BoundingBox> next) {
        rooms = next;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        rooms.forEach((origin, box) -> {
            CompoundTag room = new CompoundTag();
            room.putLong(TAG_ORIGIN, origin.asLong());
            room.putIntArray(TAG_BOX, new int[] {
                box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()});
            list.add(room);
        });
        tag.put(TAG_ROOMS, list);
        return tag;
    }

    static PortalEdgeRoomData load(CompoundTag tag) {
        Map<BlockPos, BoundingBox> read = new LinkedHashMap<>();
        for (Tag entry : tag.getList(TAG_ROOMS, Tag.TAG_COMPOUND)) {
            CompoundTag room = (CompoundTag) entry;
            int[] box = room.getIntArray(TAG_BOX);
            if (box.length != BOX_INTS) continue;
            read.put(BlockPos.of(room.getLong(TAG_ORIGIN)),
                new BoundingBox(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        PortalEdgeRoomData data = new PortalEdgeRoomData();
        data.rooms = read;
        return data;
    }
}
