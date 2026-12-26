package games.brennan.dungeontrain.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Tribute Chest whose file another program holds: nothing is lost, on any system ({@link LockedDisk}). */
final class TributeChestStoreLockedTest {

    @TempDir
    Path dir;

    private final LockedDisk disk = new LockedDisk();
    private final UUID uuid = UUID.randomUUID();

    private static ListTag list(Object... slotIdCount) {
        ListTag list = new ListTag();
        for (int i = 0; i < slotIdCount.length; i += 3) {
            CompoundTag tag = new CompoundTag();
            tag.putInt(TributeChestStore.TAG_SLOT, (Integer) slotIdCount[i]);
            tag.putString("id", (String) slotIdCount[i + 1]);
            tag.putInt("count", (Integer) slotIdCount[i + 2]);
            list.add(tag);
        }
        return list;
    }

    private TributeChestStore seeded() {
        assertTrue(new TributeChestStore(dir).setItems(uuid, "normal", list(0, "minecraft:diamond", 3)));
        assertTrue(new TributeChestStore(dir).setItems(uuid, "hard", list(4, "minecraft:emerald", 9)));
        return new TributeChestStore(dir, disk.cache());
    }

    private ListTag onDisk(String key) {
        return new TributeChestStore(dir).items(uuid, key);
    }

    @Test
    @DisplayName("a file that can't be read is not an empty chest, and is not written over")
    void unreadable() {
        TributeChestStore store = seeded();
        disk.noRead.add(store.file(uuid));
        assertNull(store.tryItems(uuid, "normal"));
        assertFalse(store.setItems(uuid, "normal", list(1, "minecraft:stick", 1)));
        disk.noRead.clear();
        assertEquals("minecraft:diamond", store.tryItems(uuid, "normal").getCompound(0).getString("id"));
        assertEquals(3, onDisk("normal").getCompound(0).getInt("count"));
    }

    @Test
    @DisplayName("a file that can't be written keeps what it held, and the store does not pretend otherwise")
    void unwritable() {
        TributeChestStore store = seeded();
        disk.noWrite.add(store.file(uuid));
        assertFalse(store.setItems(uuid, "normal", list(1, "minecraft:stick", 1)));
        assertEquals("minecraft:diamond", store.tryItems(uuid, "normal").getCompound(0).getString("id"));
        assertEquals("minecraft:diamond", onDisk("normal").getCompound(0).getString("id"));
    }

    @Test
    @DisplayName("a chest that could not be written is kept beside it, and nothing reads the older chest meanwhile")
    void owedWaits() {
        TributeChestStore store = seeded();
        assertEquals(3, store.tryItems(uuid, "normal").getCompound(0).getInt("count"));
        disk.noWrite.add(store.file(uuid));
        ListTag closing = list(0, "minecraft:diamond", 1, 2, "minecraft:stick", 5);
        assertFalse(store.setItems(uuid, "normal", closing));
        assertTrue(store.owe(uuid, "normal", closing));
        assertTrue(store.owes(uuid));
        assertNull(store.tryItems(uuid, "normal"));
        assertNull(store.tryItems(uuid, "hard"));
        assertFalse(store.setItems(uuid, "hard", new ListTag()));
        // The chest's own file is untouched so far.
        assertEquals(3, onDisk0("normal"));
    }

    private int onDisk0(String key) {
        // Read past the store: a fresh store would settle the waiting chest.
        try {
            return net.minecraft.nbt.NbtIo.readCompressed(dir.resolve(uuid + ".dat"), net.minecraft.nbt.NbtAccounter.unlimitedHeap())
                .getCompound(key).getList(TributeChestStore.TAG_ITEMS, 10).getCompound(0).getInt("count");
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    @Test
    @DisplayName("once the file can be written, the waiting chest goes in, once, and the other chests are kept")
    void owedLands() {
        TributeChestStore store = seeded();
        disk.noWrite.add(store.file(uuid));
        ListTag closing = list(0, "minecraft:diamond", 1, 2, "minecraft:stick", 5);
        assertTrue(store.owe(uuid, "normal", closing));
        disk.noWrite.clear();
        ListTag now = store.tryItems(uuid, "normal");
        assertEquals(2, now.size());
        assertEquals(1, now.getCompound(0).getInt("count"));
        assertFalse(store.owes(uuid));
        assertEquals(9, store.tryItems(uuid, "hard").getCompound(0).getInt("count"));
        assertEquals(1, onDisk0("normal"));
        assertEquals(9, onDisk0("hard"));
        // A later change is not undone by the chest that waited.
        assertTrue(store.setItems(uuid, "normal", list(0, "minecraft:diamond", 7)));
        assertEquals(7, new TributeChestStore(dir).items(uuid, "normal").getCompound(0).getInt("count"));
    }

    @Test
    @DisplayName("another game start finds the waiting chest too")
    void owedSurvivesRestart() {
        TributeChestStore store = seeded();
        disk.noWrite.add(store.file(uuid));
        assertTrue(store.owe(uuid, "normal", list(2, "minecraft:stick", 5)));
        TributeChestStore next = new TributeChestStore(dir);
        assertEquals("minecraft:stick", next.tryItems(uuid, "normal").getCompound(0).getString("id"));
        assertFalse(next.owes(uuid));
    }

    @Test
    @DisplayName("the waiting file can't be removed: the chest stays out of reach, then settles to the same contents")
    void owedNotRemoved() {
        TributeChestStore store = seeded();
        disk.noWrite.add(store.file(uuid));
        assertTrue(store.owe(uuid, "normal", list(2, "minecraft:stick", 5)));
        disk.noWrite.clear();
        disk.noDelete.add(store.owedFile(uuid));
        assertNull(store.tryItems(uuid, "normal"));
        assertFalse(store.setItems(uuid, "normal", new ListTag()));
        disk.noDelete.clear();
        assertEquals(5, store.tryItems(uuid, "normal").getCompound(0).getInt("count"));
        assertFalse(store.owes(uuid));
    }

    @Test
    @DisplayName("neither file can be written: owing says so")
    void owedFails() {
        TributeChestStore store = seeded();
        disk.noWrite.add(store.file(uuid));
        disk.noWrite.add(store.owedFile(uuid));
        assertFalse(store.owe(uuid, "normal", list(2, "minecraft:stick", 5)));
        assertFalse(store.owes(uuid));
        disk.noWrite.clear();
        assertEquals("minecraft:diamond", store.tryItems(uuid, "normal").getCompound(0).getString("id"));
    }

    @Test
    @DisplayName("a player whose chest is waiting is still listed")
    void owedPlayerIsListed() {
        TributeChestStore store = new TributeChestStore(dir, disk.cache());
        assertTrue(store.owe(uuid, "normal", list(2, "minecraft:stick", 5)));
        assertTrue(Files.exists(store.owedFile(uuid)));
        assertEquals(java.util.Set.of(uuid), new TributeChestStore(dir, disk.cache()).players());
    }
}
