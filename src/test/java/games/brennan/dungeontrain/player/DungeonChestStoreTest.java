package games.brennan.dungeontrain.player;

import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DungeonChestStoreTest {

    private static HolderLookup.Provider registries;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    /** More emeralds than any stack or int could hold. */
    private static final long EMERALDS = 5_000_000_000L;

    private static DungeonChestStore.Chest chest() {
        List<ItemStack> out = new ArrayList<>();
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) out.add(ItemStack.EMPTY);
        out.set(0, new ItemStack(Items.DIAMOND_HELMET));
        out.set(4, new ItemStack(Items.IRON_SWORD));
        out.set(9, new ItemStack(Items.TRIAL_KEY, 5));
        return new DungeonChestStore.Chest(out, EMERALDS);
    }

    private static boolean isEmpty(DungeonChestStore.Chest chest) {
        return chest.emeralds() == 0 && chest.items().stream().allMatch(ItemStack::isEmpty);
    }

    private static void assertChest(DungeonChestStore.Chest kept) {
        assertEquals(EMERALDS, kept.emeralds());
        List<ItemStack> got = kept.items();
        assertEquals(DungeonChestSlots.SIZE, got.size());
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
        assertTrue(isEmpty(store.load(a, "hard", registries)));
        assertTrue(isEmpty(store.load(b, "normal", registries)));
        String freePlay = DungeonChestStore.profileKey("normal", true);
        assertEquals("normal_freeplay", freePlay);
        assertTrue(isEmpty(store.load(a, freePlay, registries)));
        store.save(a, "hard", DungeonChestStore.Chest.empty(), registries);
        assertChest(store.load(a, "normal", registries));
    }

    @Test
    void aStagedChestReadsBackButReachesDiskOnlyOnFlush(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        store.save(player, "hard", chest(), registries);
        store.stage(player, "normal", chest(), registries);
        assertChest(store.load(player, "normal", registries));
        assertTrue(isEmpty(new DungeonChestStore(dir).load(player, "normal", registries)),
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

    /** A chest's tag as saved while it had the Tribute Key slot (12), holding {@code retired} there. */
    private static net.minecraft.nbt.CompoundTag withRetiredSlot(DungeonChestStore.Chest kept, ItemStack retired) {
        var tag = DungeonChestStore.chestTag(kept, registries);
        var entry = (net.minecraft.nbt.CompoundTag) retired.save(registries, new net.minecraft.nbt.CompoundTag());
        entry.putInt(DungeonChestStore.TAG_SLOT, DungeonChestStore.RETIRED_TRIBUTE_SLOT);
        tag.getList(DungeonChestStore.TAG_ITEMS, net.minecraft.nbt.Tag.TAG_COMPOUND).add(entry);
        return tag;
    }

    @Test
    void theRetiredTributeSlotMovesIntoTheTrialKeySlot() {
        DungeonChestStore.Chest loaded = DungeonChestStore.chestFrom(
            withRetiredSlot(chest(), new ItemStack(Items.TRIAL_KEY, 3)), registries);
        assertEquals(DungeonChestSlots.SIZE, loaded.items().size());
        assertEquals(8, loaded.items().get(9).getCount());
        assertTrue(loaded.spill().isEmpty());
    }

    @Test
    void whatTheTrialKeySlotCannotTakeSpills() {
        List<ItemStack> items = new ArrayList<>(chest().items());
        items.set(9, new ItemStack(Items.TRIAL_KEY, 62));
        DungeonChestStore.Chest loaded = DungeonChestStore.chestFrom(
            withRetiredSlot(new DungeonChestStore.Chest(items, EMERALDS), new ItemStack(Items.TRIAL_KEY, 5)), registries);
        assertEquals(64, loaded.items().get(9).getCount());
        assertEquals(1, loaded.spill().size());
        assertEquals(3, loaded.spill().get(0).getCount());
    }

    @Test
    void theRetiredSlotFillsAnEmptyTrialKeySlot() {
        List<ItemStack> items = new ArrayList<>(chest().items());
        items.set(9, ItemStack.EMPTY);
        DungeonChestStore.Chest loaded = DungeonChestStore.chestFrom(
            withRetiredSlot(new DungeonChestStore.Chest(items, EMERALDS), new ItemStack(Items.TRIAL_KEY, 2)), registries);
        assertEquals(2, loaded.items().get(9).getCount());
        assertTrue(loaded.spill().isEmpty());
    }

    @Test
    void anUnreadableFileReadsAsEmptyAndIsMovedAside(@TempDir Path dir) throws IOException {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        Files.writeString(store.file(player), "not nbt");
        assertTrue(isEmpty(store.load(player, "normal", registries)));
        assertTrue(Files.exists(dir.resolve(player + ".dat.corrupt")));
    }

    @Test
    void aSecondDamagedFileLeavesTheFirstCopyAlone(@TempDir Path dir) throws IOException {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        Files.writeString(store.file(player), "first");
        assertTrue(isEmpty(store.load(player, "normal", registries)));
        Files.writeString(store.file(player), "second");
        assertTrue(isEmpty(store.load(player, "normal", registries)));
        assertEquals("first", Files.readString(dir.resolve(player + ".dat.corrupt")));
        assertEquals("second", Files.readString(dir.resolve(player + ".dat.corrupt-2")));
    }

    @Test
    void aFileThatCannotBeReadIsNotShownEmptyNorWrittenOver(@TempDir Path dir) throws IOException {
        UUID player = UUID.randomUUID();
        new DungeonChestStore(dir).save(player, "normal", chest(), registries);
        DungeonChestStore store = new DungeonChestStore(dir);
        Path file = store.file(player);
        org.junit.jupiter.api.Assumptions.assumeTrue(lock(file));
        try {
            assertEquals(null, store.tryLoad(player, "normal", registries));
            // Someone only looking sees nothing kept, and nothing is written from that.
            assertTrue(isEmpty(store.load(player, "normal", registries)));
            store.stage(player, "hard", holding(4, new ItemStack(Items.STICK), 0), registries);
            assertFalse(store.flush(player));
            assertFalse(store.flushRemovals(player, registries));
            assertFalse(store.clearTest(player, registries));
            assertTrue(store.hasStaged(player));
        } finally {
            unlock(file);
        }
        assertFalse(Files.exists(dir.resolve(player + ".dat.corrupt")));
        assertChest(new DungeonChestStore(dir).load(player, "normal", registries));
        // Readable again: the waiting chest is written beside the one that was there all along.
        assertTrue(store.flush(player));
        DungeonChestStore fresh = new DungeonChestStore(dir);
        assertChest(fresh.load(player, "normal", registries));
        assertTrue(fresh.load(player, "hard", registries).items().get(4).is(Items.STICK));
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

    private static DungeonChestStore.Chest holding(int slot, ItemStack stack, long emeralds) {
        List<ItemStack> out = new ArrayList<>(DungeonChestStore.Chest.empty().items());
        out.set(slot, stack);
        return new DungeonChestStore.Chest(out, emeralds);
    }

    @Test
    void aWriteThatFailsKeepsTheChestForTheNextOne(@TempDir Path dir) throws Exception {
        Path folder = dir.resolve("chests");
        java.nio.file.Files.writeString(folder, "in the way");
        DungeonChestStore store = new DungeonChestStore(folder);
        UUID player = UUID.randomUUID();
        store.stage(player, "normal", chest(), registries);
        assertFalse(store.flush(player));
        assertTrue(store.hasStaged(player));
        java.nio.file.Files.delete(folder);
        assertTrue(store.flush(player));
        assertFalse(store.hasStaged(player));
        assertChest(new DungeonChestStore(folder).load(player, "normal", registries));
    }

    @Test
    void theFirstStepOnlyTakesOut(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        store.save(player, "normal", holding(9, new ItemStack(Items.TRIAL_KEY, 5), 30), registries);
        store.save(player, "hard", chest(), registries);
        // Two keys out, a sword in, ten emeralds out.
        List<ItemStack> next = new ArrayList<>(holding(9, new ItemStack(Items.TRIAL_KEY, 3), 0).items());
        next.set(4, new ItemStack(Items.IRON_SWORD));
        store.stage(player, "normal", new DungeonChestStore.Chest(next, 20), registries);

        assertTrue(store.flushRemovals(player, registries));
        DungeonChestStore.Chest between = new DungeonChestStore(dir).load(player, "normal", registries);
        assertEquals(3, between.items().get(9).getCount());
        assertTrue(between.items().get(4).isEmpty(), "what was put in waits for the inventory");
        assertEquals(20, between.emeralds());
        assertTrue(store.hasStaged(player));

        assertTrue(store.flush(player));
        DungeonChestStore.Chest after = new DungeonChestStore(dir).load(player, "normal", registries);
        assertTrue(after.items().get(4).is(Items.IRON_SWORD));
        assertChest(new DungeonChestStore(dir).load(player, "hard", registries));
    }

    @Test
    void aSwappedItemIsInNeitherStateBetweenTheSteps(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        store.save(player, "normal", holding(4, new ItemStack(Items.IRON_SWORD), 0), registries);
        store.stage(player, "normal", holding(4, new ItemStack(Items.DIAMOND_SWORD), 0), registries);
        assertTrue(store.flushRemovals(player, registries));
        assertTrue(isEmpty(new DungeonChestStore(dir).load(player, "normal", registries)));
    }

    private static DungeonChestStore.Chest chest(List<ItemStack> items, int lifeSlot, String life, long emeralds,
                                                 int sets, int shown) {
        List<String> lives = new ArrayList<>(DungeonChestStore.Chest.empty().lives());
        if (lifeSlot >= 0) lives.set(lifeSlot, life);
        return new DungeonChestStore.Chest(items, lives, emeralds, sets, shown, List.of());
    }

    @Test
    void theLastSetAndItsLifeRoundTrip(@TempDir Path dir) {
        int last = DungeonChestSlots.SIZE - 1;
        UUID player = UUID.randomUUID();
        new DungeonChestStore(dir).save(player, "normal",
            chest(holding(last, new ItemStack(Items.IRON_HOE), 0).items(), last, "life", 7, 5, 5), registries);
        DungeonChestStore.Chest kept = new DungeonChestStore(dir).load(player, "normal", registries);
        assertTrue(kept.items().get(last).is(Items.IRON_HOE));
        assertEquals("life", kept.lives().get(last));
        assertEquals(5, kept.sets());
        assertEquals(5, kept.shown());
    }

    @Test
    void noSlotIsSavedUnderTheRetiredOnesNumber() {
        for (int i = 0; i < DungeonChestSlots.SIZE; i++) {
            int saved = DungeonChestStore.savedSlot(i);
            assertTrue(saved != DungeonChestStore.RETIRED_TRIBUTE_SLOT);
            assertEquals(i, DungeonChestStore.indexOf(saved));
            if (i < DungeonChestSlots.BASE) assertEquals(i, saved, "the first set keeps its numbers");
        }
        for (int none : new int[] {-1, DungeonChestStore.RETIRED_TRIBUTE_SLOT, DungeonChestSlots.SIZE + 1}) {
            assertEquals(-1, DungeonChestStore.indexOf(none));
        }
    }

    @Test
    void aChestFromBeforeSetsIsTheFirstSet() {
        var tag = DungeonChestStore.chestTag(chest(), registries);
        assertFalse(tag.contains(DungeonChestStore.TAG_SETS));
        assertFalse(tag.contains(DungeonChestStore.TAG_SHOWN));
        DungeonChestStore.Chest loaded = DungeonChestStore.chestFrom(tag, registries);
        assertChest(loaded);
        assertEquals(1, loaded.sets());
        assertEquals(1, loaded.shown());
        assertTrue(loaded.lives().stream().allMatch(String::isEmpty));
    }

    @Test
    void theFirstStepKeepsABoughtSetAndItsPricePaid(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        List<ItemStack> none = DungeonChestStore.Chest.empty().items();
        store.save(player, "normal", chest(none, -1, "", 300, 1, 2), registries);
        store.stage(player, "normal", chest(none, -1, "", 50, 2, 2), registries);
        assertTrue(store.flushRemovals(player, registries));
        DungeonChestStore.Chest between = new DungeonChestStore(dir).load(player, "normal", registries);
        assertEquals(50, between.emeralds());
        assertEquals(2, between.sets());
    }

    @Test
    void clearTestEmptiesOnlyTheTestChests(@TempDir Path dir) {
        DungeonChestStore store = new DungeonChestStore(dir);
        UUID player = UUID.randomUUID();
        for (String profile : List.of("normal", "hard", "hard_freeplay", "perktest", "perktest_freeplay")) {
            store.save(player, profile, chest(), registries);
        }
        store.stage(player, "perktest", chest(), registries);
        assertTrue(store.clearTest(player, registries));
        for (String profile : List.of("normal", "hard", "hard_freeplay")) {
            assertChest(store.load(player, profile, registries));
        }
        assertTrue(isEmpty(store.load(player, "perktest", registries)));
        assertTrue(isEmpty(store.load(player, "perktest_freeplay", registries)));
        assertFalse(store.hasStaged(player));
    }
}
