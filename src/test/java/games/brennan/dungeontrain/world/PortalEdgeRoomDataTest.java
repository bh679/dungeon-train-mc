package games.brennan.dungeontrain.world;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rooms across the sunk band's edge survive a reload, and go when the room does. */
class PortalEdgeRoomDataTest {

    private static final BlockPos ORIGIN = new BlockPos(208_388, -14, -1);
    private static final BoundingBox BOX = new BoundingBox(208_380, -20, -30, 208_450, 10, 30);

    @Test
    @DisplayName("a room is read back as it was written")
    void roundTrip() {
        PortalEdgeRoomData data = new PortalEdgeRoomData();
        data.put(ORIGIN, BOX);
        PortalEdgeRoomData read = PortalEdgeRoomData.load(data.save(new CompoundTag(), null));
        assertEquals(List.of(BOX), read.rooms());
        read.remove(ORIGIN);
        assertTrue(read.rooms().isEmpty());
    }

    @Test
    @DisplayName("a room that grows replaces itself")
    void grows() {
        PortalEdgeRoomData data = new PortalEdgeRoomData();
        data.put(ORIGIN, BOX);
        BoundingBox bigger = new BoundingBox(208_380, -20, -30, 208_500, 10, 30);
        data.put(ORIGIN, bigger);
        assertEquals(List.of(bigger), data.rooms());
    }

    @Test
    @DisplayName("a damaged entry is skipped")
    void damaged() {
        PortalEdgeRoomData data = new PortalEdgeRoomData();
        data.put(ORIGIN, BOX);
        CompoundTag tag = data.save(new CompoundTag(), null);
        tag.getList("rooms", 10).getCompound(0).putIntArray("box", new int[] {1, 2});
        assertTrue(PortalEdgeRoomData.load(tag).rooms().isEmpty());
    }
}
