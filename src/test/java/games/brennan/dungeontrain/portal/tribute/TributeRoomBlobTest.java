package games.brennan.dungeontrain.portal.tribute;

import static org.junit.jupiter.api.Assertions.assertSame;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomBlobTest {

    private static CompoundTag snapshot(int l, int h, int w) {
        CompoundTag snap = new CompoundTag();
        snap.putInt("v", 2);
        snap.putInt("l", l);
        snap.putInt("h", h);
        snap.putInt("w", w);
        snap.put("cells", new ListTag());
        return snap;
    }

    private static CompoundTag item(String id) {
        CompoundTag item = new CompoundTag();
        item.putString("id", id);
        item.putInt("count", 1);
        return item;
    }

    /** A room with a chest holding an apple and bread, a shulker in it holding another apple, and a framed apple. */
    private static CompoundTag roomWithApples() {
        CompoundTag snap = snapshot(11, 7, 13);
        CompoundTag shulker = item("minecraft:shulker_box");
        CompoundTag parts = new CompoundTag();
        ListTag inside = new ListTag();
        CompoundTag wrapped = new CompoundTag();
        wrapped.putInt("slot", 0);
        wrapped.put("item", item("dungeontrain:violet_core"));
        inside.add(wrapped);
        parts.put("minecraft:container", inside);
        shulker.put("components", parts);
        ListTag items = new ListTag();
        CompoundTag apple = item("dungeontrain:cosmic_apple");
        apple.putByte("Slot", (byte) 0);
        items.add(apple);
        CompoundTag bread = item("minecraft:bread");
        bread.putByte("Slot", (byte) 1);
        items.add(bread);
        shulker.putByte("Slot", (byte) 2);
        items.add(shulker);
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.put("Items", items);
        CompoundTag cell = new CompoundTag();
        cell.put("b", chest);
        ListTag cells = new ListTag();
        cells.add(cell);
        snap.put("cells", cells);
        CompoundTag frame = new CompoundTag();
        frame.putString("id", "minecraft:item_frame");
        frame.put("Item", item("dungeontrain:celestial_bite"));
        CompoundTag ent = new CompoundTag();
        ent.put("n", frame);
        ListTag ents = new ListTag();
        ents.add(ent);
        snap.put("ents", ents);
        return snap;
    }

    @Test
    void neverHoldsCosmicApples() {
        TributeRoomBlob blob = new TributeRoomBlob("abc", "Brennan", roomWithApples(), 3, 1234L, "normal");
        String kept = blob.snapshot().toString();
        assertFalse(kept.contains("dungeontrain:cosmic_apple"), kept);
        assertFalse(kept.contains("dungeontrain:violet_core"), kept);
        assertFalse(kept.contains("dungeontrain:celestial_bite"), kept);
        assertTrue(kept.contains("minecraft:bread"), kept);
        assertTrue(kept.contains("minecraft:shulker_box"), kept);
        assertTrue(kept.contains("minecraft:item_frame"), kept);
    }

    @Test
    void aSavedFileWithApplesLosesThemWhenRead() {
        CompoundTag file = new TributeRoomBlob("abc", "Brennan", snapshot(11, 7, 13), 3, 1234L, "normal").encode();
        file.put(TributeRoomBlob.TAG_SNAPSHOT, roomWithApples());
        String read = TributeRoomBlob.decode(file).snapshot().toString();
        assertFalse(read.contains("dungeontrain:cosmic_apple"), read);
        assertTrue(read.contains("minecraft:bread"), read);
    }

    @Test
    void aSaveCarriesNoApples() {
        TributeRoomBlob saved = TributeRoomBlob.initial("abc", "", snapshot(11, 7, 13)).saved(roomWithApples(), "Brennan", 9L, "normal");
        assertFalse(saved.encode().toString().contains("dungeontrain:cosmic_apple"));
    }

    @Test
    void roundTripsThroughNbt() {
        TributeRoomBlob blob = new TributeRoomBlob("abc", "Brennan", snapshot(11, 7, 13), 3, 1234L, "normal");
        TributeRoomBlob back = TributeRoomBlob.decode(blob.encode());
        assertEquals(blob.owner(), back.owner());
        assertEquals(blob.ownerName(), back.ownerName());
        assertEquals(blob.snapshot(), back.snapshot());
        assertEquals(blob.revision(), back.revision());
        assertEquals(blob.savedAtMs(), back.savedAtMs());
        assertEquals(blob.difficulty(), back.difficulty());
        assertNull(back.report());
    }

    @Test
    void initialIsDefaultAndSavedIsNot() {
        TributeRoomBlob initial = TributeRoomBlob.initial("abc", "Brennan", snapshot(11, 7, 13));
        assertTrue(initial.isDefault());
        TributeRoomBlob saved = initial.saved(snapshot(11, 7, 13), "Brennan", 99L, "hard");
        assertFalse(saved.isDefault());
        assertEquals(1, saved.revision());
        assertEquals("abc", saved.owner());
        assertEquals("hard", saved.difficulty());
    }

    @Test
    void matchesOnlyItsOwnBox() {
        TributeRoomBlob blob = TributeRoomBlob.initial("abc", "", snapshot(11, 7, 13));
        assertTrue(blob.matches(new net.minecraft.core.Vec3i(11, 7, 13)));
        assertFalse(blob.matches(new net.minecraft.core.Vec3i(11, 7, 11)));
    }

    @Test
    void decodeRefusesForeignTags() {
        assertNull(TributeRoomBlob.decode(null));
        assertNull(TributeRoomBlob.decode(new CompoundTag()));
    }

    @Test
    void toPortalRoomBlobCarriesOwnerAndNoLease() {
        TributeRoomBlob blob = TributeRoomBlob.initial("abc", "", snapshot(11, 7, 13));
        assertEquals("abc", blob.toPortalRoomBlob().owner());
        assertFalse(blob.toPortalRoomBlob().isLeased());
    }

    @Test
    void reportRidesWithTheRoomAndSurvivesASave() {
        TributeRoomBlob blob = TributeRoomBlob.initial("abc", "Brennan", snapshot(11, 7, 13))
            .withReport(new byte[] {1, 2, 3}, "Brennan fell from a high place", 55L);
        assertTrue(blob.hasReport());
        TributeRoomBlob back = TributeRoomBlob.decode(blob.encode());
        assertArrayEquals(new byte[] {1, 2, 3}, back.report());
        assertEquals("Brennan fell from a high place", back.reportMessage());
        assertEquals(55L, back.reportAtMs());
        TributeRoomBlob saved = back.saved(snapshot(11, 7, 13), "Brennan", 99L, "hard");
        assertTrue(saved.hasReport(), "a save keeps the last death");
        assertFalse(TributeRoomBlob.initial("abc", "", snapshot(11, 7, 13)).hasReport());
    }

    @Test
    void withSnapshotIsTheSameSave() {
        TributeRoomBlob blob = new TributeRoomBlob("abc", "Brennan", snapshot(11, 7, 13), 3, 1234L, "normal")
            .withReport(new byte[]{1}, "fell", 5L);
        assertSame(blob, blob.withSnapshot(blob.snapshot()));
        CompoundTag other = snapshot(11, 7, 13);
        other.putString("extra", "x");
        TributeRoomBlob shown = blob.withSnapshot(other);
        assertEquals(other, shown.snapshot());
        assertEquals(3, shown.revision(), "putting pictures back is not a save");
        assertEquals(1234L, shown.savedAtMs());
        assertTrue(shown.hasReport());
    }

    private static CompoundTag ent(String id) {
        CompoundTag nbt = new CompoundTag();
        nbt.putString("id", id);
        CompoundTag ent = new CompoundTag();
        ent.putString("id", id);
        ent.put("n", nbt);
        return ent;
    }

    @Test
    void theLaidRoomHasNoBoatsButKeepsTheRest() {
        CompoundTag snap = snapshot(11, 7, 13);
        ListTag ents = new ListTag();
        ents.add(ent("minecraft:chest_boat"));
        ents.add(ent("minecraft:chest_minecart"));
        ents.add(ent("minecraft:boat"));
        ents.add(ent("minecraft:painting"));
        snap.put("ents", ents);
        TributeRoomBlob blob = TributeRoomBlob.initial("abc", "", snap);

        CompoundTag laid = blob.toPortalRoomBlob().snapshot();

        ListTag kept = laid.getList("ents", net.minecraft.nbt.Tag.TAG_COMPOUND);
        assertEquals(2, kept.size());
        assertEquals("minecraft:chest_minecart", kept.getCompound(0).getString("id"));
        assertEquals("minecraft:painting", kept.getCompound(1).getString("id"));
        assertEquals(11, laid.getInt("l"));
        assertTrue(laid.contains("cells"));
        assertEquals(4, blob.snapshot().getList("ents", net.minecraft.nbt.Tag.TAG_COMPOUND).size(),
            "the save itself is untouched");
    }
}
