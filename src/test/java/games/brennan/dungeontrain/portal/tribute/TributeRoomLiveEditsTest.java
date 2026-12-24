package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TributeRoomLiveEditsTest {

    private static CompoundTag cell(int x, int y, int z, String block) {
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{x, y, z}));
        CompoundTag state = new CompoundTag();
        state.putString("Name", block);
        cell.put("s", state);
        return cell;
    }

    private static CompoundTag base() {
        CompoundTag base = new CompoundTag();
        base.putInt("v", 2);
        base.putInt("l", 9);
        base.putInt("h", 7);
        base.putInt("w", 9);
        ListTag cells = new ListTag();
        cells.add(cell(0, 0, 0, "minecraft:stone"));
        cells.add(cell(1, 0, 0, "minecraft:oak_planks"));
        base.put("cells", cells);
        ListTag ents = new ListTag();
        CompoundTag frame = new CompoundTag();
        frame.put("id", StringTag.valueOf("minecraft:item_frame"));
        ents.add(frame);
        base.put("ents", ents);
        base.putString("extra", "kept");
        return base;
    }

    private static String blockAt(CompoundTag snap, int x, int y, int z) {
        ListTag cells = snap.getList("cells", Tag.TAG_COMPOUND);
        for (int i = 0; i < cells.size(); i++) {
            int[] p = cells.getCompound(i).getIntArray("p");
            if (p[0] == x && p[1] == y && p[2] == z) return cells.getCompound(i).getCompound("s").getString("Name");
        }
        return null;
    }

    @Test
    void placedAndBrokenCellsFoldOntoTheStoredRoom() {
        CompoundTag delta = new CompoundTag();
        ListTag set = new ListTag();
        set.add(cell(2, 1, 3, "minecraft:glowstone"));
        delta.put("set", set);
        ListTag del = new ListTag();
        del.add(new IntArrayTag(new int[]{1, 0, 0}));
        delta.put("del", del);

        CompoundTag out = TributeRoomLiveEdits.fold(base(), delta);

        assertEquals("minecraft:glowstone", blockAt(out, 2, 1, 3));
        assertNull(blockAt(out, 1, 0, 0), "a broken own block leaves air");
        assertEquals("minecraft:stone", blockAt(out, 0, 0, 0), "cells not in the delta are untouched");
    }

    @Test
    void theLiveRoomsEntitiesNeverReplaceTheStoredOnes() {
        CompoundTag delta = new CompoundTag();
        delta.put("set", new ListTag());
        delta.put("del", new ListTag());
        delta.put("ents", new ListTag()); // the live room's (here: none)

        CompoundTag stored = base();
        CompoundTag out = TributeRoomLiveEdits.fold(stored, delta);

        assertEquals(1, out.getList("ents", Tag.TAG_COMPOUND).size());
        assertEquals("kept", out.getString("extra"));
        assertEquals(9, out.getInt("l"));
        assertEquals(stored, base(), "the stored tag is not changed");
    }

    @Test
    void anEditIsQueuedOnlyInABlockTheOwnerPlaced() {
        BlockPos placed = new BlockPos(2, 1, 3);
        Set<BlockPos> pending = new HashSet<>();

        assertFalse(TributeRoomLiveEdits.queueEdit(Set.of(placed), pending, new BlockPos(2, 1, 4)));
        assertTrue(pending.isEmpty(), "what was already in the room is never written back");

        assertTrue(TributeRoomLiveEdits.queueEdit(Set.of(placed), pending, placed));
        assertEquals(Set.of(placed), pending);
    }

    @Test
    void aPhotoHungLaterReplacesTheEmptyFrameStored() {
        CompoundTag stored = base();
        CompoundTag empty = cell(2, 1, 3, "dungeontrain:photograph_frame");
        empty.put("b", new CompoundTag());
        stored.getList("cells", Tag.TAG_COMPOUND).add(empty);

        CompoundTag hung = cell(2, 1, 3, "dungeontrain:photograph_frame");
        CompoundTag held = new CompoundTag();
        held.putString("Item", "photo");
        hung.put("b", held);
        ListTag set = new ListTag();
        set.add(hung);
        CompoundTag delta = new CompoundTag();
        delta.put("set", set);
        delta.put("del", new ListTag());

        ListTag cells = TributeRoomLiveEdits.fold(stored, delta).getList("cells", Tag.TAG_COMPOUND);

        assertEquals(3, cells.size(), "the frame is replaced, not added twice");
        assertTrue(cells.stream().anyMatch(c -> "photo".equals(((CompoundTag) c).getCompound("b").getString("Item"))));
    }

    @Test
    void anItemPutOnAPedestalReplacesTheEmptyOneStored() {
        CompoundTag stored = base();
        CompoundTag empty = cell(2, 1, 3, "betterend:quartz_pedestal");
        empty.put("b", new CompoundTag());
        stored.getList("cells", Tag.TAG_COMPOUND).add(empty);

        CompoundTag full = cell(2, 1, 3, "betterend:quartz_pedestal");
        CompoundTag held = new CompoundTag();
        held.putString("active_item", "diamond");
        full.put("b", held);
        ListTag set = new ListTag();
        set.add(full);
        CompoundTag delta = new CompoundTag();
        delta.put("set", set);
        delta.put("del", new ListTag());

        ListTag cells = TributeRoomLiveEdits.fold(stored, delta).getList("cells", Tag.TAG_COMPOUND);

        assertEquals(3, cells.size(), "the pedestal is replaced, not added twice");
        assertTrue(cells.stream().anyMatch(c -> "diamond".equals(((CompoundTag) c).getCompound("b").getString("active_item"))));
    }

    @Test
    void builtBlocksReachTheRoomOnlyOnceThePlayerIsSaved() {
        assertEquals(TributeRoomStore.Landed.NO,
            TributeRoomLiveEdits.inOrder(() -> false, () -> { throw new AssertionError("the room was written first"); }));
        assertEquals(TributeRoomStore.Landed.YES, TributeRoomLiveEdits.inOrder(() -> true, () -> TributeRoomStore.Landed.YES));
    }

    private static final BlockPos CELL = new BlockPos(2, 1, 3);

    private static TributeRoomLiveEdits.Edits editing() {
        TributeRoomLiveEdits.Edits edits = new TributeRoomLiveEdits.Edits("a");
        edits.pending.add(CELL);
        edits.lastChangeTick = 1000;
        return edits;
    }

    @Test
    void aPlacedBlockIsSavedAfterAQuietTimeWithTheShortWait() {
        TributeRoomLiveEdits.Edits edits = editing();
        assertFalse(edits.isDue(1000 + TributeRoomLiveEdits.SAVE_DELAY_TICKS - 1, true));
        assertFalse(edits.isDue(1000 + TributeRoomLiveEdits.SAVE_DELAY_TICKS, false));
        assertTrue(edits.isDue(1000 + TributeRoomLiveEdits.SAVE_DELAY_TICKS, true));
        assertEquals(TributeRoomStore.PLAY_WAIT, edits.playWait());

        edits.saved(edits.takePending(), TributeRoomStore.Landed.NO, 1100);
        assertEquals(TributeRoomStore.PLAY_WAIT, edits.playWait(), "tried again no longer than the first time");
    }

    @Test
    void aBrokenBlockIsSavedAtOnceWithTheLongWait() {
        TributeRoomLiveEdits.Edits edits = editing();
        edits.blockCameOut();
        assertTrue(edits.isDue(1001, false));
        assertEquals(TributeRoomStore.LAST_WAIT, edits.playWait());
        assertTrue(TributeRoomStore.LAST_WAIT.compareTo(TributeRoomStore.PLAY_WAIT) > 0);
    }

    @Test
    void aPhotoTakenOutIsSavedAtOnceWithTheLongWaitAlongWithAllTheOwnerPlaced() {
        var edits = new TributeRoomLiveEdits.Edits("x");
        BlockPos frame = new BlockPos(1, 2, 3), wall = new BlockPos(1, 2, 4);
        edits.placed.add(frame);
        edits.placed.add(wall);
        assertTrue(edits.cameOutOf(frame));
        assertTrue(edits.isDue(1, false), "the next tick, before the photo can be picked up");
        assertEquals(TributeRoomStore.LAST_WAIT, edits.playWait());
        assertEquals(Set.of(frame, wall), edits.pending);
    }

    @Test
    void nothingIsSavedForWhatCameOutOfABlockTheOwnerDidNotPlace() {
        var edits = new TributeRoomLiveEdits.Edits("x");
        edits.placed.add(new BlockPos(1, 2, 4));
        assertFalse(edits.cameOutOf(new BlockPos(1, 2, 3)));
        assertTrue(edits.pending.isEmpty());
        assertEquals(TributeRoomStore.PLAY_WAIT, edits.playWait());
    }

    @Test
    void aBrokenBlockKeepsTheLongWaitUntilASaveLands() {
        TributeRoomLiveEdits.Edits edits = editing();
        edits.blockCameOut();
        for (TributeRoomStore.Landed failed : new TributeRoomStore.Landed[]{TributeRoomStore.Landed.NO, TributeRoomStore.Landed.UNKNOWN}) {
            Set<BlockPos> cells = edits.takePending();
            assertEquals(Set.of(CELL), cells);
            assertTrue(edits.pending.isEmpty());
            edits.saved(cells, failed, 2000);
            assertEquals(Set.of(CELL), edits.pending);
            assertEquals(TributeRoomStore.LAST_WAIT, edits.playWait());
            assertFalse(edits.isDue(2001, true), "not tried again every tick");
            assertTrue(edits.isDue(2000 + TributeRoomLiveEdits.SAVE_DELAY_TICKS, true));
        }
        edits.saved(edits.takePending(), TributeRoomStore.Landed.YES, 3000);
        assertTrue(edits.pending.isEmpty());
        edits.pending.add(CELL);
        assertEquals(TributeRoomStore.PLAY_WAIT, edits.playWait());
    }

    /** What a fold gave when it copied the whole room, twice. */
    private static CompoundTag copyingFold(CompoundTag base, CompoundTag delta) {
        CompoundTag cellsOnly = delta.copy();
        cellsOnly.remove("ents");
        CompoundTag out = base.copy();
        out.put("cells", games.brennan.dungeontrain.train.CarriageBlockSnapshot.applyDeltaCells(base, cellsOnly).getList("cells", Tag.TAG_COMPOUND));
        return out;
    }

    @Test
    void aFoldThatSharesGivesWhatOneThatCopiesDidAndChangesNeitherTag() {
        CompoundTag delta = new CompoundTag();
        ListTag set = new ListTag();
        set.add(cell(1, 0, 0, "minecraft:glowstone"));
        set.add(cell(8, 6, 8, "minecraft:chest"));
        set.add(cell(8, 6, 8, "minecraft:barrel"));
        delta.put("set", set);
        ListTag del = new ListTag();
        del.add(new IntArrayTag(new int[]{0, 0, 0}));
        del.add(new IntArrayTag(new int[]{5, 5, 5}));
        delta.put("del", del);
        delta.put("ents", new ListTag());
        CompoundTag base = base(), baseWas = base.copy(), deltaWas = delta.copy();
        CompoundTag out = TributeRoomLiveEdits.fold(base, delta);
        assertEquals(copyingFold(base, delta), out);
        assertEquals(copyingFold(out, new CompoundTag()), TributeRoomLiveEdits.fold(out, new CompoundTag()));
        assertEquals(baseWas, base);
        assertEquals(deltaWas, delta);
        // The next save's fold must not reach back into this one's.
        CompoundTag next = new CompoundTag();
        ListTag gone = new ListTag();
        gone.add(new IntArrayTag(new int[]{8, 6, 8}));
        next.put("del", gone);
        CompoundTag outWas = out.copy();
        TributeRoomLiveEdits.fold(out, next);
        assertEquals(outWas, out);
    }

    @Test
    void anAppleBuiltIntoTheRoomIsNeverSaved() {
        CompoundTag chest = cell(2, 1, 3, "minecraft:chest");
        ListTag items = new ListTag();
        for (String id : new String[]{"dungeontrain:cosmic_apple", "minecraft:apple"}) {
            CompoundTag item = new CompoundTag();
            item.putString("id", id);
            items.add(item);
        }
        CompoundTag be = new CompoundTag();
        be.put("Items", items);
        chest.put("b", be);
        CompoundTag delta = new CompoundTag();
        ListTag set = new ListTag();
        set.add(chest);
        delta.put("set", set);
        TributeRoomBlob room = new TributeRoomBlob("a", "Ash", base(), 1, 1L, "hard");
        String saved = room.saved(TributeRoomLiveEdits.fold(room.snapshot(), delta), "Ash", 2L, "hard").encode().toString();
        assertFalse(saved.contains("cosmic_apple"));
        assertTrue(saved.contains("minecraft:apple"));
        // Nor one put into a copy of a room already checked.
        CompoundTag tampered = TributeRoomLiveEdits.fold(room.snapshot(), new CompoundTag()).copy();
        tampered.getList("cells", Tag.TAG_COMPOUND).add(chest.copy());
        assertFalse(room.withSnapshot(tampered).encode().toString().contains("cosmic_apple"));
    }
}
