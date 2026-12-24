package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.tribute.LockedDisk;
import games.brennan.dungeontrain.tribute.TributeChestContents;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import net.minecraft.SharedConstants;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** A visit's record made while the Tribute Chest's file could not be read: it never stands for an empty chest. */
final class TributeVisitUnknownChestTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000ab");
    private static RegistryAccess registries;

    @TempDir
    Path dir;

    @BeforeAll
    static void boot() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static TributeVisitRecord record(boolean loseAll) {
        TributeVisitRecord.Visit visit = new TributeVisitRecord.Visit("world", "save", "minecraft:overworld", 1, 2, 3, 0);
        return TributeVisitRecord.of(PLAYER, "hard", "survival|hard", visit, new CompoundTag(), new ListTag(),
            new ListTag(), new ListTag(), new ListTag(), new CompoundTag()).withLoseAll(loseAll);
    }

    private static ListTag chest(ItemStack... stacks) {
        TributeChestContents contents = TributeChestContents.parse(new ListTag(), registries);
        for (int i = 0; i < stacks.length; i++) contents.set(i, stacks[i]);
        return contents.toTag(registries);
    }

    private static int count(TributeChestContents contents, Item item) {
        int n = 0;
        for (int slot = 0; slot < TributeChestStore.SIZE; slot++) {
            if (contents.get(slot).is(item)) n += contents.get(slot).getCount();
        }
        return n;
    }

    @Test
    @DisplayName("an unread chest is noted as unknown, and the record still reads back")
    void unknownIsNoted() {
        TributeVisitRecord unknown = record(false).withTributeChest(null);
        assertTrue(unknown.tributeUnknown());
        assertTrue(unknown.tributeChest().isEmpty());
        TributeVisitRecord decoded = TributeVisitRecord.decode(unknown.tag().copy());
        assertNotNull(decoded);
        assertTrue(decoded.tributeUnknown());
    }

    @Test
    @DisplayName("an older record, and one of an empty chest, know their chest")
    void knownByDefault() {
        assertFalse(record(false).tributeUnknown());
        assertFalse(record(false).withTributeChest(new ListTag()).tributeUnknown());
    }

    @Test
    @DisplayName("unknown and empty are different states: learning the chest is worth writing the record again")
    void unknownIsNotEmpty() {
        TributeVisitRecord unknown = record(false).withTributeChest(null);
        assertFalse(unknown.sameState(record(false).withTributeChest(new ListTag())));
        TributeVisitRecord learned = unknown.withTributeChest(chest(new ItemStack(Items.DIAMOND, 3)));
        assertFalse(learned.tributeUnknown());
        assertEquals(1, learned.tributeChest().size());
    }

    @Test
    @DisplayName("a record that knows its chest is put back as it is, without reading the file")
    void knownStays() {
        TributeVisitRecord known = record(false).withTributeChest(chest(new ItemStack(Items.DIAMOND, 3)));
        assertSame(known, TributeVisitRestore.withKnownTribute(known, () -> fail("the file was read")));
    }

    @Test
    @DisplayName("unknown, and the file still can't be read: nothing may be put back")
    void stillUnreadable() {
        assertNull(TributeVisitRestore.withKnownTribute(record(true).withTributeChest(null), () -> null));
    }

    @Test
    @DisplayName("unknown, and the file reads now: what it holds is kept, and what was carried goes on top")
    void fileIsTheChest() {
        TributeVisitRecord unknown = record(true).withTributeChest(null);
        TributeVisitRecord known = TributeVisitRestore.withKnownTribute(unknown, () -> chest(new ItemStack(Items.DIAMOND, 3)));
        assertNotNull(known);
        assertFalse(known.tributeUnknown());
        TributeVisitRestore.Placed placed = TributeVisitRestore.place(known, List.of(new ItemStack(Items.IRON_SWORD)), 27, registries);
        assertEquals(3, count(placed.tribute(), Items.DIAMOND));
        assertEquals(1, count(placed.tribute(), Items.IRON_SWORD));
        // Cut short and run again, from the record: the same chest, not one more sword.
        TributeVisitRestore.Placed again = TributeVisitRestore.place(TributeVisitRecord.decode(known.tag().copy()),
            List.of(new ItemStack(Items.IRON_SWORD)), 27, registries);
        assertEquals(placed.tribute().toTag(registries), again.tribute().toTag(registries));
    }

    @Test
    @DisplayName("file held by another program as the visit begins: the record is unknown, and the chest outlives the restore")
    void lockedAtFirstRead() {
        ListTag real = chest(new ItemStack(Items.DIAMOND, 3), new ItemStack(Items.NETHERITE_SWORD));
        assertTrue(new TributeChestStore(dir).setItems(PLAYER, "hard", real));
        LockedDisk disk = new LockedDisk();
        TributeChestStore store = new TributeChestStore(dir, disk.cache());
        disk.noRead.add(dir.resolve(PLAYER + ".dat"));

        TributeVisitRecord atCheckpoint = record(false).withTributeChest(store.tryItems(PLAYER, "hard"));
        assertTrue(atCheckpoint.tributeUnknown());

        // Next login, file free again. What would be written to the chest is what it already holds.
        disk.noRead.clear();
        TributeVisitRecord restoring = TributeVisitRestore.withKnownTribute(atCheckpoint, () -> store.tryItems(PLAYER, "hard"));
        assertNotNull(restoring);
        TributeVisitRestore.Placed placed = TributeVisitRestore.place(restoring, List.of(), 27, registries);
        assertEquals(3, count(placed.tribute(), Items.DIAMOND));
        assertEquals(1, count(placed.tribute(), Items.NETHERITE_SWORD));
        assertTrue(store.setItems(PLAYER, "hard", placed.tribute().toTag(registries)));
        assertEquals(real, new TributeChestStore(dir).items(PLAYER, "hard"));
    }
}
