package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** The tribute room visit's crash record: its room delta, its store, and what a restore works out from it. */
class TributeVisitRecordTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static RegistryAccess registries;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    // ---- helpers ----

    private static CompoundTag cell(int x, int y, int z, String block) {
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{x, y, z}));
        cell.put("s", StringTag.valueOf(block));
        return cell;
    }

    private static CompoundTag snapshot(CompoundTag... cells) {
        CompoundTag snap = new CompoundTag();
        snap.putInt("v", 2);
        snap.putInt("l", 11);
        snap.putInt("h", 7);
        snap.putInt("w", 13);
        ListTag list = new ListTag();
        list.addAll(List.of(cells));
        snap.put("cells", list);
        snap.put("ents", new ListTag());
        return snap;
    }

    private static Map<String, String> blocks(CompoundTag snap) {
        Map<String, String> out = new HashMap<>();
        for (Tag t : snap.getList("cells", Tag.TAG_COMPOUND)) {
            CompoundTag c = (CompoundTag) t;
            out.put(java.util.Arrays.toString(c.getIntArray("p")), c.getString("s"));
        }
        return out;
    }

    private static ListTag chestOf(int slot, ItemStack stack) {
        CompoundTag entry = new CompoundTag();
        entry.putByte("Slot", (byte) slot);
        ListTag out = new ListTag();
        out.add(stack.save(registries, entry));
        return out;
    }

    private static TributeVisitRecord record(String level, ListTag chest, ListTag before) {
        TributeVisitRecord.Visit visit = new TributeVisitRecord.Visit("world", level, "minecraft:overworld", 1, 2, 3, 0);
        return TributeVisitRecord.of(PLAYER, "hard", "survival|hard", visit, new CompoundTag(), new ListTag(),
            chest, before, new ListTag(), new CompoundTag());
    }

    private static int count(List<ItemStack> stacks, net.minecraft.world.item.Item item) {
        return stacks.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    // ---- the room ----

    @Test
    void deltaHoldsOnlyWhatChangedAndFoldsBackToTheSameRoom() {
        CompoundTag base = snapshot(cell(0, 0, 0, "stone"), cell(1, 0, 0, "chest empty"), cell(2, 0, 0, "dirt"));
        CompoundTag now = snapshot(cell(0, 0, 0, "stone"), cell(1, 0, 0, "chest with diamonds"), cell(3, 0, 0, "gold"));
        CompoundTag delta = TributeRoomDelta.between(base, now);
        assertEquals(2, delta.getList("set", Tag.TAG_COMPOUND).size());
        assertEquals(1, delta.getList("del", Tag.TAG_INT_ARRAY).size());
        assertFalse(delta.contains("ents"), "unchanged entities are not stored");
        assertEquals(blocks(now), blocks(TributeRoomDelta.apply(base, delta)));
    }

    @Test
    void anUntouchedRoomIsAnEmptyDelta() {
        CompoundTag base = snapshot(cell(0, 0, 0, "stone"));
        CompoundTag delta = TributeRoomDelta.between(base, base.copy());
        assertTrue(delta.getList("set", Tag.TAG_COMPOUND).isEmpty());
        assertTrue(delta.getList("del", Tag.TAG_INT_ARRAY).isEmpty());
    }

    @Test
    void aSavedRoomIsRestoredFromItsDelta() {
        TributeRoomBlob base = new TributeRoomBlob("abc", "B", snapshot(cell(0, 0, 0, "stone")), 4, 10L, "hard");
        TributeRoomBlob now = base.saved(snapshot(cell(0, 0, 0, "stone"), cell(1, 0, 0, "chest")), "B", 20L, "hard");
        CompoundTag room = TributeVisitRoom.encode(base, now);
        TributeRoomBlob back = TributeVisitRoom.restored(room, Optional.of(base), 30L).orElseThrow();
        assertEquals(5, back.revision());
        assertEquals(30L, back.savedAtMs());
        assertEquals(blocks(now.snapshot()), blocks(back.snapshot()));
    }

    @Test
    void aRoomSavedSinceIsLeftAlone() {
        TributeRoomBlob base = new TributeRoomBlob("abc", "B", snapshot(cell(0, 0, 0, "stone")), 4, 10L, "hard");
        TributeRoomBlob now = base.saved(snapshot(), "B", 20L, "hard");
        assertTrue(TributeVisitRoom.restored(TributeVisitRoom.encode(base, now), Optional.of(now), 30L).isEmpty());
    }

    @Test
    void aRoomNeverSavedBeforeIsKeptWhole() {
        TributeRoomBlob base = TributeRoomBlob.initial("abc", "B", snapshot(cell(0, 0, 0, "stone")));
        TributeRoomBlob now = base.saved(snapshot(cell(1, 0, 0, "chest")), "B", 20L, "hard");
        CompoundTag room = TributeVisitRoom.encode(base, now);
        TributeRoomBlob back = TributeVisitRoom.restored(room, Optional.empty(), 30L).orElseThrow();
        assertEquals(1, back.revision());
        assertEquals(blocks(now.snapshot()), blocks(back.snapshot()));
        assertTrue(TributeVisitRoom.restored(room, Optional.of(back), 40L).isEmpty(), "a second restore does nothing");
    }

    @Test
    void whenARoomWasCapturedIsNotAChange() {
        TributeRoomBlob base = new TributeRoomBlob("abc", "B", snapshot(cell(0, 0, 0, "stone")), 4, 10L, "hard");
        assertEquals(TributeVisitRoom.encode(base, base.saved(snapshot(), "B", 20L, "hard")),
            TributeVisitRoom.encode(base, base.saved(snapshot(), "B", 99L, "hard")));
    }

    private static CompoundTag hopper(int cooldown, int items) {
        CompoundTag cell = cell(0, 0, 0, "hopper");
        CompoundTag be = new CompoundTag();
        be.putInt("TransferCooldown", cooldown);
        be.putInt("VideoPlaybackTicks", cooldown);
        be.putInt("items", items);
        cell.put("b", be);
        return cell;
    }

    @Test
    void timersThatRunByThemselvesAreNotAChange() {
        for (int revision : new int[]{0, 4}) {
            TributeRoomBlob base = new TributeRoomBlob("abc", "B", snapshot(hopper(1, 0)), revision, 10L, "hard");
            TributeRoomBlob later = base.saved(snapshot(hopper(7, 0)), "B", 20L, "hard");
            TributeRoomBlob moved = base.saved(snapshot(hopper(7, 3)), "B", 20L, "hard");
            assertEquals(TributeVisitRoom.encode(base, base.saved(snapshot(hopper(1, 0)), "B", 20L, "hard")),
                TributeVisitRoom.encode(base, later));
            assertNotEquals(TributeVisitRoom.encode(base, later), TributeVisitRoom.encode(base, moved));
            assertEquals(7, later.snapshot().getList("cells", Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("b").getInt("TransferCooldown"), "the room itself is not touched");
        }
    }

    // ---- the record ----

    @Test
    void theSameStateIsNotWorthWritingAgain() {
        ListTag chest = chestOf(0, new ItemStack(Items.DIAMOND, 11));
        TributeVisitRecord first = record("World 1", chest, new ListTag());
        assertTrue(record("World 1", chest, chest).sameState(first));
        assertFalse(record("World 1", new ListTag(), chest).sameState(first));
        assertFalse(first.sameState(null));
    }

    @Test
    void onlyAChestThisVisitLeftMayBeWrittenOver() {
        ListTag now = chestOf(0, new ItemStack(Items.DIAMOND, 11));
        ListTag before = chestOf(0, new ItemStack(Items.DIAMOND, 12));
        ListTag elsewhere = chestOf(0, new ItemStack(Items.EMERALD, 1));
        ListTag target = chestOf(1, new ItemStack(Items.GOLD_INGOT, 7));
        TributeVisitRecord record = record("World 1", now, before);
        assertTrue(record.knowsChest(now));
        assertTrue(record.knowsChest(before));
        assertFalse(record.knowsChest(elsewhere));
        assertFalse(record.knowsChest(target));
        assertTrue(record.withTarget(target).knowsChest(target), "a restore cut short is finished");
        assertTrue(record("World 1", new ListTag(), new ListTag()).knowsChest(new CompoundTag().getList("none", Tag.TAG_COMPOUND)));
    }

    private static CompoundTag dungeon(ItemStack sword) {
        CompoundTag entry = (CompoundTag) sword.save(registries, new CompoundTag());
        entry.putInt("Slot", 4);
        ListTag items = new ListTag();
        items.add(entry);
        CompoundTag out = new CompoundTag();
        out.put("Items", items);
        return out;
    }

    @Test
    void theDungeonChestIsPartOfTheState() {
        CompoundTag none = new CompoundTag(), sword = dungeon(new ItemStack(Items.IRON_SWORD));
        TributeVisitRecord record = record("World 1", new ListTag(), new ListTag());
        TributeVisitRecord took = record.withDungeonChest("normal", none, sword);
        assertFalse(record.withDungeonChest("normal", sword, sword).sameState(took));
        assertTrue(record.withDungeonChest("normal", none, none).sameState(took));
        TributeVisitRecord back = TributeVisitRecord.decode(took.tag().copy());
        assertEquals("normal", back.dungeonProfile());
        assertEquals(none, back.dungeonChest());
    }

    @Test
    void onlyADungeonChestThisVisitLeftMayBeWrittenOver() {
        CompoundTag before = dungeon(new ItemStack(Items.IRON_SWORD)), now = dungeon(new ItemStack(Items.DIAMOND_SWORD));
        TributeVisitRecord record = record("World 1", new ListTag(), new ListTag()).withDungeonChest("normal", now, before);
        assertTrue(record.knowsDungeonChest(before, registries));
        assertTrue(record.knowsDungeonChest(now, registries));
        assertFalse(record.knowsDungeonChest(dungeon(new ItemStack(Items.STONE_SWORD)), registries));
    }

    @Test
    void anOlderRecordStillReads() {
        TributeVisitRecord old = TributeVisitRecord.decode(record("World 1", new ListTag(), new ListTag()).tag());
        assertNotNull(old);
        assertTrue(old.dungeonProfile().isEmpty());
        assertFalse(old.knowsDungeonChest(new CompoundTag(), registries));
        assertFalse(old.loseAll());
    }

    @Test
    void whatWasCarriedGoesInTheEnderChestWhereItIsKept() {
        TributeVisitRecord record = record("World 1", chestOf(0, new ItemStack(Items.DIAMOND, 2)), new ListTag());
        TributeVisitRestore.Placed placed = TributeVisitRestore.place(record, List.of(new ItemStack(Items.IRON_SWORD)), 27, registries);
        assertTrue(placed.tribute().isEmptyOfStacks());
        assertEquals(1, count(TributeVisitChest.stacks(placed.ender().chest(), registries), Items.IRON_SWORD));
        assertEquals(2, count(TributeVisitChest.stacks(placed.ender().chest(), registries), Items.DIAMOND));
    }

    @Test
    void whatWouldBeLostOnLeavingGoesInTheTributeChest() {
        TributeVisitRecord record = record("World 1", chestOf(0, new ItemStack(Items.DIAMOND, 2)), new ListTag()).withLoseAll(true);
        TributeVisitRestore.Placed placed = TributeVisitRestore.place(record, List.of(new ItemStack(Items.IRON_SWORD)), 27, registries);
        List<ItemStack> tribute = TributeVisitChest.stacks(placed.tribute().toTag(registries), registries);
        assertEquals(1, count(tribute, Items.IRON_SWORD));
        assertEquals(2, count(tribute, Items.DIAMOND));
        assertTrue(placed.ender().chest().isEmpty());
        assertTrue(placed.ender().overflow().isEmpty());
    }

    @Test
    void pastAFullTributeChestNothingIsLost() {
        TributeVisitRecord record = record("World 1", chestOf(0, new ItemStack(Items.DIAMOND, 2)), new ListTag()).withLoseAll(true);
        List<ItemStack> owned = java.util.Collections.nCopies(60, new ItemStack(Items.IRON_SWORD));
        TributeVisitRestore.Placed placed = TributeVisitRestore.place(record, owned, 27, registries);
        List<ItemStack> all = new java.util.ArrayList<>(TributeVisitChest.stacks(placed.tribute().toTag(registries), registries));
        assertEquals(27, all.size());
        all.addAll(TributeVisitChest.stacks(placed.ender().chest(), registries));
        all.addAll(placed.ender().overflow());
        assertEquals(60, count(all, Items.IRON_SWORD));
        assertEquals(2, count(all, Items.DIAMOND));
    }

    // ---- a visit that ended, and its room's save ----

    private static TributeVisitSave save(boolean landed) {
        TributeRoomBlob base = new TributeRoomBlob("abc", "B", snapshot(cell(0, 0, 0, "stone")), 4, 10L, "hard");
        return TributeVisitSave.of(landed, base, base.saved(snapshot(cell(0, 0, 0, "stone"), cell(1, 0, 0, "chest")), "B", 20L, "hard"));
    }

    @Test
    void aSaveThatLandedLeavesNoRecord(@TempDir Path dir) {
        TributeVisitRecordStore store = new TributeVisitRecordStore(dir);
        TributeVisitRecord last = record("", new ListTag(), new ListTag());
        assertTrue(store.write(last));
        TributeVisitCheckpoints.settle(store, PLAYER, last, save(true));
        assertFalse(store.hasAny(PLAYER));

        assertTrue(store.write(last));
        TributeVisitCheckpoints.settle(store, PLAYER, last, TributeVisitSave.NOTHING);
        assertFalse(store.hasAny(PLAYER), "nothing to save is not a failed save");
    }

    @Test
    void aSaveThatFailedLeavesTheRoomAloneInARecord(@TempDir Path dir) {
        TributeVisitRecordStore store = new TributeVisitRecordStore(dir);
        TributeVisitRecord last = record("", chestOf(0, new ItemStack(Items.DIAMOND)), new ListTag());
        assertTrue(store.write(last));
        TributeVisitSave failed = save(false);

        TributeVisitCheckpoints.settle(store, PLAYER, last, failed);
        TributeVisitRecord kept = store.read(PLAYER, "hard").orElseThrow();
        assertTrue(kept.roomOnly());
        assertFalse(last.roomOnly());
        assertTrue(kept.chest().isEmpty(), "what they carried and kept is theirs already: none of it is in the record");
        assertTrue(kept.carried().isEmpty());
        TributeRoomBlob back = TributeVisitRoom.restored(kept.room(), Optional.of(failed.base()), 30L).orElseThrow();
        assertEquals(5, back.revision());
        assertEquals(blocks(failed.room().snapshot()), blocks(back.snapshot()));
        assertTrue(TributeVisitRoom.restored(kept.room(), Optional.of(back), 40L).isEmpty(), "once written, there is nothing left to do");
    }

    @Test
    void aFailedSaveWithNoRecordBeforeItStillKeepsTheRoom(@TempDir Path dir) {
        TributeVisitRecordStore store = new TributeVisitRecordStore(dir);
        TributeVisitCheckpoints.settle(store, PLAYER, null, save(false));
        assertTrue(store.read(PLAYER, "hard").orElseThrow().roomOnly());
    }

    // ---- the room keeps the key the visit began with ----

    @Test
    void aVisitSavesUnderTheKeyItsRoomWasLoadedUnder() {
        TributeRoomBlob base = new TributeRoomBlob("aa", "Sam", snapshot(cell(0, 0, 0, "minecraft:stone")), 3, 1L, "hard");
        assertEquals("hard", TributeVisitRoom.keyOf(base, () -> TributeRoomKeys.FREE_PLAY),
            "a run that turned Free Play mid-visit still saves the room it loaded");
        assertEquals("easy", TributeVisitRoom.keyOf(base.withKey(""), () -> "easy"), "a room naming no key takes the fallback");
    }

    @Test
    void aRecordedRoomNamesItsOwnKey() {
        TributeRoomBlob base = new TributeRoomBlob("aa", "Sam", snapshot(cell(0, 0, 0, "minecraft:stone")), 3, 1L, "hard");
        TributeRoomBlob now = base.saved(snapshot(cell(0, 0, 0, "minecraft:gold_block")), "Sam", 2L, "hard");
        CompoundTag room = TributeVisitRoom.encode(base, now);
        assertEquals("hard", TributeVisitRoom.key(room, TributeRoomKeys.FREE_PLAY), "not the record's key");
        TributeRoomBlob back = TributeVisitRoom.restored(room, java.util.Optional.of(base), 9L).orElseThrow();
        assertEquals("hard", back.difficulty());
        assertEquals("minecraft:gold_block", blocks(back.snapshot()).get("[0, 0, 0]"));
        assertEquals("easy", TributeVisitRoom.key(new CompoundTag(), "easy"), "an older record falls back to its own key");
    }

    // ---- the store ----

    @Test
    void storesReadsAndDeletes(@TempDir Path dir) {
        TributeVisitRecordStore store = new TributeVisitRecordStore(dir);
        TributeVisitRecord record = record("World 1", chestOf(0, new ItemStack(Items.DIAMOND, 11)), new ListTag());
        assertFalse(store.hasAny(PLAYER));
        assertTrue(store.write(record));
        assertTrue(store.hasAny(PLAYER));
        assertEquals(record, store.read(PLAYER, "hard").orElseThrow());
        assertTrue(store.read(PLAYER, "easy").isEmpty(), "another difficulty waits for its own run");
        assertEquals(Set.of("World 1"), store.crashedLevelIds());
        store.delete(PLAYER, "hard");
        assertFalse(store.hasAny(PLAYER));
        assertTrue(store.crashedLevelIds().isEmpty());
    }

    @Test
    void aRestoredRecordIsNeverReadAgainButStillNamesItsWorld(@TempDir Path dir, @TempDir Path saves) throws IOException {
        TributeVisitRecordStore store = new TributeVisitRecordStore(dir);
        TributeVisitRecord record = record("World 1", new ListTag(), new ListTag());
        store.write(record);
        store.forgetGoneWorlds(saves);
        assertTrue(store.hasAny(PLAYER), "a record still waiting outlives its world");
        assertTrue(store.holdsItemsFrom(PLAYER, "world"));
        Files.createDirectory(saves.resolve("World 1"));
        assertTrue(store.markRestored(record));
        assertTrue(store.read(PLAYER, "hard").isEmpty());
        store.forgetGoneWorlds(saves);
        assertEquals(Set.of("World 1"), store.crashedLevelIds());
        assertTrue(store.holdsItemsFrom(PLAYER, "world"));
        assertFalse(store.holdsItemsFrom(PLAYER, "another world"));
        Files.delete(saves.resolve("World 1"));
        store.forgetGoneWorlds(saves);
        assertTrue(store.crashedLevelIds().isEmpty());
    }

    @Test
    void aBrokenFileIsMovedAsideNotDeleted(@TempDir Path dir) throws IOException {
        TributeVisitRecordStore store = new TributeVisitRecordStore(dir);
        Files.writeString(dir.resolve(PLAYER + ".hard.nbt"), "not a record");
        assertTrue(store.read(PLAYER, "hard").isEmpty());
        assertFalse(store.hasAny(PLAYER));
        try (Stream<Path> files = Files.list(dir)) {
            assertTrue(files.anyMatch(f -> f.toString().endsWith(".unused")));
        }
    }

    // ---- what goes into the next run ----

    @Test
    void kitCopiesNeverReachTheNextRunEvenWorn() {
        ItemStack wornPick = new ItemStack(Items.DIAMOND_PICKAXE);
        wornPick.setDamageValue(40);
        List<ItemStack> own = TributeVisitCarried.without(
            List.of(wornPick, new ItemStack(Items.DIRT, 30), new ItemStack(Items.GOLD_INGOT, 7)),
            List.of(new ItemStack(Items.DIAMOND_PICKAXE), new ItemStack(Items.DIRT, 20)));
        assertEquals(0, count(own, Items.DIAMOND_PICKAXE));
        assertEquals(10, count(own, Items.DIRT));
        assertEquals(7, count(own, Items.GOLD_INGOT));
    }

    @Test
    void carriedItemsFillTheChestThenOverflow() {
        ListTag chest = chestOf(0, new ItemStack(Items.DIAMOND, 60));
        TributeVisitChest.Filled filled = TributeVisitChest.add(chest, 2,
            List.of(new ItemStack(Items.DIAMOND, 10), new ItemStack(Items.GOLD_INGOT, 7)), registries);
        assertEquals(2, filled.chest().size());
        assertEquals(64, filled.chest().getCompound(0).getInt("count"));
        assertEquals(6, filled.chest().getCompound(1).getInt("count"));
        assertEquals(7, count(filled.overflow(), Items.GOLD_INGOT));
    }

    @Test
    void addingNothingLeavesTheChestTagIdentical() {
        ListTag chest = chestOf(3, new ItemStack(Items.DIAMOND, 11));
        assertEquals(chest, TributeVisitChest.add(chest, 27, List.of(), registries).chest());
    }
}
