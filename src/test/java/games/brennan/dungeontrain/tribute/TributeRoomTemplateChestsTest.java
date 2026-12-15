package games.brennan.dungeontrain.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** The bundled tribute room, which every player's starts as, has one of each chest. */
class TributeRoomTemplateChestsTest {

    @Test
    void holdsOneDungeonChestAndOneTributeChest() throws Exception {
        try (InputStream in = getClass().getResourceAsStream("/data/dungeontrain/portals/room/tribute.nbt")) {
            assertNotNull(in);
            CompoundTag tag = NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap());
            assertEquals(1, count(tag, "dungeontrain:dungeon_chest"));
            assertEquals(1, count(tag, "dungeontrain:tribute_chest"));
        }
    }

    private static long count(CompoundTag tag, String block) {
        ListTag palette = tag.getList("palette", Tag.TAG_COMPOUND);
        return tag.getList("blocks", Tag.TAG_COMPOUND).stream()
            .filter(b -> palette.getCompound(((CompoundTag) b).getInt("state")).getString("Name").equals(block)).count();
    }
}
