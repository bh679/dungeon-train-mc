package games.brennan.dungeontrain.world;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DungeonTrainWorldDataTributeOwnersTest {

    @Test
    void ownersComeBackAsSaved() {
        Map<Integer, String> owners = new LinkedHashMap<>();
        owners.put(12, "0123456789abcdef0123456789abcdef");
        owners.put(-3, "fedcba9876543210fedcba9876543210");
        assertEquals(owners, DungeonTrainWorldData.decodeTributeRoomOwners(DungeonTrainWorldData.encodeTributeRoomOwners(owners)));
    }

    @Test
    void aWorldSavedBeforeHasNone() {
        assertTrue(DungeonTrainWorldData.decodeTributeRoomOwners(new CompoundTag()).isEmpty());
    }

    @Test
    void damagedEntriesAreSkipped() {
        CompoundTag tag = new CompoundTag();
        tag.putString("12", "0123456789abcdef0123456789abcdef");
        tag.putString("twelve", "0123456789abcdef0123456789abcdef");
        tag.putString("13", "");
        assertEquals(Map.of(12, "0123456789abcdef0123456789abcdef"), DungeonTrainWorldData.decodeTributeRoomOwners(tag));
    }
}
