package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.player.CheckedNbtCache;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a hopper brings is held, then written once ({@link TributeChestStore#hold}, {@link TributeChestStore#flush}). */
final class TributeChestStoreHoldTest {

    @TempDir
    Path dir;

    private final LockedDisk locks = new LockedDisk();
    private int writes;
    private final UUID uuid = UUID.randomUUID();

    /** Counts the files put in place, and refuses the ones {@link #locks} does. */
    private TributeChestStore counting() {
        return new TributeChestStore(dir, new CheckedNbtCache(new CheckedNbtCache.Disk() {
            @Override
            public byte[] read(Path file) throws java.io.IOException {
                return locks.read(file);
            }

            @Override
            public void move(Path from, Path to, StandardCopyOption... options) throws java.io.IOException {
                locks.move(from, to, options);
                writes++;
            }
        }));
    }

    private static ListTag diamonds(int count) {
        CompoundTag tag = new CompoundTag();
        tag.putInt(TributeChestStore.TAG_SLOT, 0);
        tag.putString("id", "minecraft:diamond");
        tag.putInt("count", count);
        ListTag list = new ListTag();
        list.add(tag);
        return list;
    }

    private static int count(ListTag items) {
        return items.isEmpty() ? 0 : items.getCompound(0).getInt("count");
    }

    private int inFile(String key) {
        CompoundTag root = new TributeChestStore(dir).onDisk(uuid);
        return count(TributeChestStore.itemsIn(root, key));
    }

    @Test
    @DisplayName("a stack brought item by item is written once, and every reader sees it before that")
    void oneWrite() {
        TributeChestStore store = counting();
        for (int n = 1; n <= 64; n++) {
            assertTrue(store.hold(uuid, "normal", diamonds(n)));
            assertEquals(n, count(store.tryItems(uuid, "normal")));
        }
        assertEquals(0, writes);
        assertEquals(64, count(TributeChestStore.itemsIn(store.current(uuid), "normal")), "a backup has them too");
        assertFalse(Files.exists(store.file(uuid)));
        assertTrue(store.flush(uuid));
        assertEquals(1, writes);
        assertEquals(64, inFile("normal"));
        assertTrue(store.flush(uuid));
        assertEquals(1, writes, "nothing left to write");
    }

    @Test
    @DisplayName("chests under two keys both land")
    void twoKeys() {
        TributeChestStore store = counting();
        store.hold(uuid, "normal", diamonds(3));
        store.hold(uuid, "freeplay", diamonds(5));
        assertTrue(store.flush(uuid));
        assertEquals(3, inFile("normal"));
        assertEquals(5, inFile("freeplay"));
    }

    @Test
    @DisplayName("a normal save takes what is held along, and an older held chest never lands over it")
    void savedMeanwhile() {
        TributeChestStore store = counting();
        store.hold(uuid, "normal", diamonds(3));
        store.hold(uuid, "freeplay", diamonds(5));
        assertTrue(store.setItems(uuid, "normal", diamonds(9)));
        assertEquals(9, inFile("normal"));
        assertEquals(5, inFile("freeplay"));
        assertTrue(store.flush(uuid));
        assertEquals(1, writes);
        assertEquals(9, inFile("normal"));
    }

    @Test
    @DisplayName("the file can't be written: what is held stays, no more is taken, and it lands once it can be")
    void refusedUntilWritten() {
        TributeChestStore store = counting();
        store.setItems(uuid, "normal", diamonds(1));
        store.hold(uuid, "normal", diamonds(3));
        locks.noWrite.add(store.file(uuid));
        assertFalse(store.flush(uuid));
        assertFalse(store.hold(uuid, "normal", diamonds(4)));
        assertFalse(store.setItems(uuid, "normal", diamonds(9)));
        assertEquals(3, count(store.tryItems(uuid, "normal")));
        assertEquals(1, inFile("normal"));
        locks.noWrite.clear();
        assertTrue(store.hold(uuid, "normal", diamonds(4)));
        assertTrue(store.flush(uuid));
        assertEquals(4, inFile("normal"));
    }

    @Test
    @DisplayName("the file can't be read: nothing is written over it")
    void unreadable() {
        TributeChestStore store = counting();
        store.setItems(uuid, "hard", diamonds(7));
        store.hold(uuid, "normal", diamonds(3));
        store.clearCache();
        store.hold(uuid, "normal", diamonds(3));
        locks.noRead.add(store.file(uuid));
        assertFalse(store.flush(uuid));
        locks.noRead.clear();
        assertTrue(store.flush(uuid));
        assertEquals(7, inFile("hard"));
        assertEquals(3, inFile("normal"));
    }

    @Test
    @DisplayName("leaving while the file can't be written: it is owed, and stored by the next game")
    void owedOnLeaving() {
        TributeChestStore store = counting();
        store.setItems(uuid, "normal", diamonds(1));
        store.hold(uuid, "normal", diamonds(3));
        locks.noWrite.add(store.file(uuid));
        assertTrue(store.flushOrOwe(uuid));
        assertTrue(store.owes(uuid));
        assertNull(store.tryItems(uuid, "normal"));
        store.clearCache();
        assertEquals(3, count(new TributeChestStore(dir).tryItems(uuid, "normal")));
    }

    @Test
    @DisplayName("neither file can be written: it stays held, for another try")
    void neither() {
        TributeChestStore store = counting();
        store.hold(uuid, "normal", diamonds(3));
        locks.noWrite.add(store.file(uuid));
        locks.noWrite.add(store.owedFile(uuid));
        assertFalse(store.flushOrOwe(uuid));
        assertEquals(3, count(store.tryItems(uuid, "normal")));
        locks.noWrite.clear();
        store.flushAll();
        assertEquals(3, inFile("normal"));
    }
}
