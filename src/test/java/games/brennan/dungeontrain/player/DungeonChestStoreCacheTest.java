package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Dungeon Chest store answers from memory only what a fresh read of the disk would say. */
class DungeonChestStoreCacheTest {

    private static final UUID PLAYER = UUID.randomUUID();
    private static HolderLookup.Provider registries;

    @TempDir
    Path dir;
    private DungeonChestStore store;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    @BeforeEach
    void setUp() {
        store = new DungeonChestStore(dir);
    }

    private static DungeonChestStore.Chest keys(int count, long emeralds) {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) out.add(ItemStack.EMPTY);
        out.set(9, new ItemStack(Items.TRIAL_KEY, count));
        return new DungeonChestStore.Chest(out, emeralds);
    }

    private void assertInStep() {
        CompoundTag disk = StoredChestFile.read(store.file(PLAYER));
        for (String profile : disk.getAllKeys()) {
            assertEquals(disk.getCompound(profile), store.tag(PLAYER, profile, true), profile);
        }
        if (!store.hasStaged(PLAYER)) assertEquals(disk, store.current(PLAYER));
    }

    private int keysOnDisk(String profile) {
        return new DungeonChestStore(dir).load(PLAYER, profile, registries).items().get(9).getCount();
    }

    @Test
    @DisplayName("in step after writes, removals, a profile switch, a late flush and a stop")
    void inStepThroughout() {
        store.save(PLAYER, "normal", keys(5, 30), registries);
        assertInStep();
        store.stage(PLAYER, "normal", keys(3, 20), registries);
        assertInStep();
        assertTrue(store.flushRemovals(PLAYER, registries));
        assertInStep();
        assertTrue(store.flush(PLAYER));
        assertInStep();
        store.save(PLAYER, "hard", keys(7, 0), registries);
        assertInStep();
        assertEquals(3, keysOnDisk("normal"));
        assertEquals(7, keysOnDisk("hard"));
        store.save(PLAYER, "normal", keys(4, 20), registries);
        assertInStep();
        assertEquals(7, store.load(PLAYER, "hard", registries).items().get(9).getCount());

        // Changed as they left, written by the stop; then the next world.
        store.stage(PLAYER, "normal", keys(6, 20), registries);
        store.flushAll();
        store.clearCache();
        assertFalse(store.hasStaged(PLAYER));
        assertInStep();
        assertEquals(6, store.load(PLAYER, "normal", registries).items().get(9).getCount());
    }

    @Test
    @DisplayName("only taking out is one write, and the chest is right after it")
    void takingOutWritesOnce() throws IOException {
        store.save(PLAYER, "normal", keys(5, 30), registries);
        store.stage(PLAYER, "normal", keys(3, 30), registries);
        assertTrue(store.flushRemovals(PLAYER, registries));
        FileTime past = FileTime.fromMillis(System.currentTimeMillis() - 60_000);
        Files.setLastModifiedTime(store.file(PLAYER), past);
        assertTrue(store.flush(PLAYER));
        assertFalse(store.hasStaged(PLAYER));
        assertEquals(past.toMillis(), Files.getLastModifiedTime(store.file(PLAYER)).toMillis(), "not written again");
        assertEquals(3, keysOnDisk("normal"));
        assertInStep();
    }

    @Test
    @DisplayName("a file put there by a restore is used, and not written over with what was remembered")
    void restoredFileWins() throws IOException {
        store.save(PLAYER, "normal", keys(1, 0), registries);
        DungeonChestStore other = new DungeonChestStore(dir.resolve("backup"));
        other.save(PLAYER, "normal", keys(9, 0), registries);
        other.save(PLAYER, "easy", keys(8, 0), registries);
        Files.copy(other.file(PLAYER), store.file(PLAYER), StandardCopyOption.REPLACE_EXISTING);
        assertEquals(9, store.load(PLAYER, "normal", registries).items().get(9).getCount());
        store.save(PLAYER, "hard", keys(2, 0), registries);
        assertEquals(9, keysOnDisk("normal"));
        assertEquals(8, keysOnDisk("easy"));
        assertInStep();
    }

    @Test
    @DisplayName("a write that fails leaves the chest staged and the disk's state known")
    void failedWrite() throws IOException {
        store.save(PLAYER, "normal", keys(5, 0), registries);
        Path inTheWay = dir.resolve(PLAYER + ".dat.tmp");
        Files.createDirectory(inTheWay);
        store.stage(PLAYER, "normal", keys(2, 0), registries);
        assertFalse(store.flushRemovals(PLAYER, registries));
        assertFalse(store.flush(PLAYER));
        assertTrue(store.hasStaged(PLAYER));
        assertInStep();
        assertEquals(5, keysOnDisk("normal"));
        Files.delete(inTheWay);
        assertTrue(store.flush(PLAYER));
        assertEquals(2, keysOnDisk("normal"));
        assertInStep();
    }

    @Test
    @DisplayName("editing what was handed out changes nothing that is kept")
    void handedOutIsNotShared() {
        CompoundTag data = new CompoundTag();
        data.putInt("n", 1);
        List<ItemStack> items = new ArrayList<>(keys(5, 0).items());
        items.get(9).set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        store.save(PLAYER, "normal", new DungeonChestStore.Chest(items, 10), registries);
        items.get(9).shrink(1);

        ItemStack loaded = store.load(PLAYER, "normal", registries).items().get(9);
        loaded.shrink(4);
        CustomData.update(DataComponents.CUSTOM_DATA, loaded, tag -> tag.putInt("n", 2));
        store.tag(PLAYER, "normal", true).putLong(DungeonChestStore.TAG_EMERALDS, 999);

        DungeonChestStore.Chest again = store.load(PLAYER, "normal", registries);
        assertEquals(5, again.items().get(9).getCount());
        assertEquals(1, again.items().get(9).get(DataComponents.CUSTOM_DATA).copyTag().getInt("n"));
        assertEquals(10, again.emeralds());
        assertInStep();
    }
}
