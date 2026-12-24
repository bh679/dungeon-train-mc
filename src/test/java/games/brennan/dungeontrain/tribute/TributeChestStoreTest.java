package games.brennan.dungeontrain.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TributeChestStoreTest {

    @TempDir
    Path dir;

    private static CompoundTag item(int slot, String id, int count) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putInt("count", count);
        tag.putInt(TributeChestStore.TAG_SLOT, slot);
        return tag;
    }

    private static ListTag list(CompoundTag... items) {
        ListTag list = new ListTag();
        for (CompoundTag item : items) list.add(item);
        return list;
    }

    @Test
    void unknownPlayerHasAnEmptyChest() {
        TributeChestStore store = new TributeChestStore(dir);
        assertTrue(store.items(UUID.randomUUID(), "normal").isEmpty());
        assertFalse(store.anyHasItems("normal"));
    }

    @Test
    void itemsRoundTripThroughDiskPerKey() {
        TributeChestStore store = new TributeChestStore(dir);
        UUID uuid = UUID.randomUUID();
        assertTrue(store.setItems(uuid, "normal", list(item(0, "minecraft:diamond", 3))));
        assertTrue(store.setItems(uuid, "freeplay", list(item(5, "minecraft:stick", 1))));
        TributeChestStore fresh = new TributeChestStore(dir);
        assertEquals("minecraft:diamond", fresh.items(uuid, "normal").getCompound(0).getString("id"));
        assertEquals(5, fresh.items(uuid, "freeplay").getCompound(0).getInt(TributeChestStore.TAG_SLOT));
        assertTrue(fresh.anyHasItems("normal"));
        assertFalse(fresh.anyHasItems("hard"));
    }

    @Test
    void readsAreCopies() {
        TributeChestStore store = new TributeChestStore(dir);
        UUID uuid = UUID.randomUUID();
        store.setItems(uuid, "normal", list(item(0, "minecraft:diamond", 3)));
        store.items(uuid, "normal").clear();
        assertEquals(1, store.items(uuid, "normal").size());
    }

    @Test
    void sanitizeDropsBadSlotsAndDuplicates() {
        ListTag clean = TributeChestStore.sanitize(list(
            item(0, "minecraft:diamond", 1),
            item(0, "minecraft:emerald", 1),
            item(27, "minecraft:stick", 1),
            item(-1, "minecraft:stick", 1),
            new CompoundTag()));
        assertEquals(1, clean.size());
        assertEquals("minecraft:diamond", clean.getCompound(0).getString("id"));
    }

    @Test
    void sanitizeKeepsNoCosmicApples() {
        CompoundTag shulker = item(2, "minecraft:shulker_box", 1);
        CompoundTag parts = new CompoundTag();
        ListTag inside = new ListTag();
        CompoundTag wrapped = new CompoundTag();
        wrapped.putInt("slot", 0);
        CompoundTag core = new CompoundTag();
        core.putString("id", "dungeontrain:violet_core");
        core.putInt("count", 1);
        wrapped.put("item", core);
        inside.add(wrapped);
        parts.put("minecraft:container", inside);
        shulker.put("components", parts);
        ListTag clean = TributeChestStore.sanitize(list(
            item(0, "dungeontrain:cosmic_apple", 1),
            item(1, "minecraft:bread", 1),
            shulker));
        assertEquals(2, clean.size());
        assertEquals("minecraft:bread", clean.getCompound(0).getString("id"));
        assertEquals("minecraft:shulker_box", clean.getCompound(1).getString("id"));
        assertFalse(clean.toString().contains("violet_core"), clean.toString());
    }

    @Test
    void corruptFileIsMovedAsideNotLost() throws IOException {
        TributeChestStore store = new TributeChestStore(dir);
        UUID uuid = UUID.randomUUID();
        Files.createDirectories(store.file(uuid).getParent());
        Files.writeString(store.file(uuid), "not nbt");
        assertTrue(store.items(uuid, "normal").isEmpty());
        assertTrue(Files.exists(store.file(uuid).resolveSibling(store.file(uuid).getFileName() + ".corrupt")));
    }

    @Test
    void aSecondCorruptFileLeavesTheFirstCopyAlone() throws IOException {
        TributeChestStore store = new TributeChestStore(dir);
        UUID uuid = UUID.randomUUID();
        Files.createDirectories(store.file(uuid).getParent());
        Files.writeString(store.file(uuid), "first");
        assertTrue(store.items(uuid, "normal").isEmpty());
        store.clearCache();
        Files.writeString(store.file(uuid), "second");
        assertTrue(store.items(uuid, "normal").isEmpty());
        assertEquals("first", Files.readString(dir.resolve(uuid + ".dat.corrupt")));
        assertEquals("second", Files.readString(dir.resolve(uuid + ".dat.corrupt-2")));
    }

    @Test
    void aFileThatCannotBeReadIsNotShownEmptyNorWrittenOver() throws IOException {
        UUID uuid = UUID.randomUUID();
        assertTrue(new TributeChestStore(dir).setItems(uuid, "normal", list(item(0, "minecraft:diamond", 3))));
        TributeChestStore store = new TributeChestStore(dir);
        Path file = store.file(uuid);
        org.junit.jupiter.api.Assumptions.assumeTrue(lock(file));
        try {
            assertEquals(null, store.tryItems(uuid, "normal"));
            assertTrue(store.items(uuid, "normal").isEmpty());
            assertFalse(store.setItems(uuid, "normal", list(item(1, "minecraft:stick", 1))));
            assertFalse(store.setItems(uuid, "hard", list(item(1, "minecraft:stick", 1))));
        } finally {
            unlock(file);
        }
        assertFalse(Files.exists(dir.resolve(uuid + ".dat.corrupt")));
        // Not remembered as empty: the same store reads the chest once it can.
        assertEquals("minecraft:diamond", store.tryItems(uuid, "normal").getCompound(0).getString("id"));
        assertEquals(3, new TributeChestStore(dir).items(uuid, "normal").getCompound(0).getInt("count"));
    }

    /** Take away every permission, as a program holding the file would; false where the disk can't (Windows, root). */
    private static boolean lock(Path file) throws IOException {
        try {
            Files.setPosixFilePermissions(file, java.util.Set.of());
        } catch (UnsupportedOperationException e) {
            return false;
        }
        return !Files.isReadable(file);
    }

    private static void unlock(Path file) throws IOException {
        Files.setPosixFilePermissions(file, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
    }

    @Test
    void whatABackupTakesIsWhatTheDiskHolds() throws IOException {
        TributeChestStore store = new TributeChestStore(dir);
        UUID uuid = UUID.randomUUID();
        assertTrue(store.current(uuid).isEmpty());
        store.setItems(uuid, "normal", list(item(0, "minecraft:diamond", 3)));
        store.setItems(uuid, "hard", list(item(1, "minecraft:stick", 2)));
        assertEquals(store.onDisk(uuid), store.current(uuid));
        store.setItems(uuid, "normal", new ListTag());
        assertEquals(store.onDisk(uuid), store.current(uuid));
        assertEquals(1, store.items(uuid, "hard").size());
        store.clearCache();
        assertEquals(store.onDisk(uuid), store.current(uuid));
        Files.writeString(store.file(uuid), "not nbt");
        org.junit.jupiter.api.Assertions.assertNull(store.current(uuid));
        assertTrue(Files.isRegularFile(store.file(uuid)), "left where it is");
    }

    @Test
    void aRestoredFileIsKeptWhenAnotherKeyIsSaved() throws IOException {
        TributeChestStore store = new TributeChestStore(dir), other = new TributeChestStore(dir.resolve("backup"));
        UUID uuid = UUID.randomUUID();
        store.setItems(uuid, "normal", list(item(0, "minecraft:diamond", 3)));
        other.setItems(uuid, "easy", list(item(0, "minecraft:stick", 9)));
        Files.copy(other.file(uuid), store.file(uuid), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        store.setItems(uuid, "hard", list(item(0, "minecraft:dirt", 1)));
        assertEquals(1, new TributeChestStore(dir).items(uuid, "easy").size());
    }
}
