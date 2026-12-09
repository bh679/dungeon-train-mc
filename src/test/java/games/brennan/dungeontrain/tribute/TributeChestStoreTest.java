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
    void corruptFileIsMovedAsideNotLost() throws IOException {
        TributeChestStore store = new TributeChestStore(dir);
        UUID uuid = UUID.randomUUID();
        Files.createDirectories(store.file(uuid).getParent());
        Files.writeString(store.file(uuid), "not nbt");
        assertTrue(store.items(uuid, "normal").isEmpty());
        assertTrue(Files.exists(store.file(uuid).resolveSibling(store.file(uuid).getFileName() + ".corrupt")));
    }
}
