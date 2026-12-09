package games.brennan.dungeontrain.player;

import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestStoreTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static List<ItemStack> chest() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < 10; i++) out.add(ItemStack.EMPTY);
        out.set(0, new ItemStack(Items.DIAMOND_HELMET));
        out.set(4, new ItemStack(Items.IRON_SWORD));
        out.set(9, new ItemStack(Items.TRIAL_KEY, 5));
        return out;
    }

    private static void assertChest(List<ItemStack> got) {
        assertEquals(10, got.size());
        assertTrue(got.get(0).is(Items.DIAMOND_HELMET));
        assertTrue(got.get(4).is(Items.IRON_SWORD));
        assertEquals(5, got.get(9).getCount());
        assertTrue(got.get(1).isEmpty());
    }

    @Test
    void roundTripsThroughAFreshStore(@TempDir Path dir) {
        UUID player = UUID.randomUUID();
        new DungeonChestStore(dir).save(player, "normal", chest(), registries);
        assertChest(new DungeonChestStore(dir).load(player, "normal", registries));
    }

    @Test
    void profilesAndPlayersAreKeptApart(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        store.save(a, "normal", chest(), registries);
        assertTrue(store.load(a, "hard", registries).stream().allMatch(ItemStack::isEmpty));
        assertTrue(store.load(b, "normal", registries).stream().allMatch(ItemStack::isEmpty));
        String freePlay = DungeonChestStore.profileKey("normal", true);
        assertEquals("normal_freeplay", freePlay);
        assertTrue(store.load(a, freePlay, registries).stream().allMatch(ItemStack::isEmpty));
        store.save(a, "hard", List.of(), registries);
        assertChest(store.load(a, "normal", registries));
    }

    @Test
    void aStagedChestReadsBackButReachesDiskOnlyOnFlush(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        store.save(player, "hard", chest(), registries);
        store.stage(player, "normal", chest(), registries);
        assertChest(store.load(player, "normal", registries));
        assertTrue(new DungeonChestStore(dir).load(player, "normal", registries).stream().allMatch(ItemStack::isEmpty),
            "not on disk before the flush");
        store.flush(player);
        assertChest(new DungeonChestStore(dir).load(player, "normal", registries));
        assertChest(new DungeonChestStore(dir).load(player, "hard", registries));
    }

    @Test
    void sharedDifficultiesUseNormalsChest() {
        assertEquals("normal", DungeonChestStore.profileKey("hard", false, false));
        assertEquals("hard", DungeonChestStore.profileKey("hard", true, false));
        assertEquals("normal_freeplay", DungeonChestStore.profileKey("easy", false, true));
    }

    @Test
    void anUnreadableFileReadsAsEmptyAndIsMovedAside(@TempDir Path dir) throws IOException {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        Files.writeString(store.file(player), "not nbt");
        assertTrue(store.load(player, "normal", registries).stream().allMatch(ItemStack::isEmpty));
        assertTrue(Files.exists(dir.resolve(player + ".dat.corrupt")));
    }
}
