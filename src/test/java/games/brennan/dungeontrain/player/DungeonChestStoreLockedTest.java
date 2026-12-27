package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.tribute.LockedDisk;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Dungeon Chest whose file another program holds, on any system ({@link LockedDisk}). */
final class DungeonChestStoreLockedTest {

    @TempDir
    Path dir;

    private final UUID uuid = UUID.randomUUID();

    private static CompoundTag chest() {
        CompoundTag chest = new CompoundTag();
        chest.putString("mark", "kept");
        return chest;
    }

    @Test
    @DisplayName("a file that can't be read is not known, where a plain look calls it empty")
    void unreadableIsUnknown() {
        assertTrue(new DungeonChestStore(dir).replace(uuid, "p", chest()));
        LockedDisk disk = new LockedDisk();
        DungeonChestStore store = new DungeonChestStore(dir, disk.cache());
        disk.noRead.add(store.file(uuid));
        assertNull(store.tryTag(uuid, "p"));
        assertTrue(store.tag(uuid, "p", false).isEmpty());
        disk.noRead.clear();
        assertEquals(chest(), store.tryTag(uuid, "p"));
    }

    @Test
    @DisplayName("no file at all is an empty chest, and known")
    void noFileIsEmpty() {
        assertTrue(new DungeonChestStore(dir, new LockedDisk().cache()).tryTag(uuid, "p").isEmpty());
    }
}
