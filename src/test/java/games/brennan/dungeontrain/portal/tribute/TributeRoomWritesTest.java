package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.portal.tribute.TributeVisitWaitingRoom.Outcome;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Whatever writes a room's file, the room an earlier visit could not save goes in first, or nothing is written. */
class TributeRoomWritesTest {

    private static final UUID PLAYER = UUID.fromString("0f3c9a51-77aa-4b1e-9c2d-f00000000abc");
    private static final String OWNER = TributeRoomStore.dashless(PLAYER);
    private static final Vec3i SIZE = new Vec3i(11, 7, 13);

    @TempDir
    Path roomsDir;
    @TempDir
    Path recordsDir;
    private TributeVisitRecordStore records;
    private boolean diskFails;
    private TributeRoomWrites writes;

    @BeforeEach
    void setUp() {
        records = new TributeVisitRecordStore(recordsDir);
        writes = new TributeRoomWrites(() -> roomsDir, records,
            (file, blob) -> !diskFails && TributeRoomStore.write(file, blob), new long[]{1L});
    }

    // ---- helpers ----

    private static CompoundTag cell(int x, String block) {
        CompoundTag cell = new CompoundTag();
        cell.put("p", new IntArrayTag(new int[]{x, 0, 0}));
        cell.put("s", StringTag.valueOf(block));
        return cell;
    }

    private static CompoundTag snapshot(Vec3i size, String... blocks) {
        ListTag cells = new ListTag();
        for (int i = 0; i < blocks.length; i++) if (!blocks[i].isEmpty()) cells.add(cell(i, blocks[i]));
        CompoundTag snap = new CompoundTag();
        snap.putInt("v", 2);
        snap.putInt("l", size.getX());
        snap.putInt("h", size.getY());
        snap.putInt("w", size.getZ());
        snap.put("cells", cells);
        snap.put("ents", new ListTag());
        return snap;
    }

    private static TributeRoomBlob room(int revision, String... blocks) {
        return new TributeRoomBlob(OWNER, "Sam", snapshot(SIZE, blocks), revision, 10L, "hard");
    }

    private Path file() {
        return roomsDir.resolve(OWNER + ".hard.nbt");
    }

    private TributeRoomBlob onDisk() {
        return TributeRoomStore.readFile(file()).orElseThrow();
    }

    private static List<String> blocks(TributeRoomBlob room) {
        return room.snapshot().getList("cells", Tag.TAG_COMPOUND).stream().map(c -> ((CompoundTag) c).getString("s")).sorted().toList();
    }

    private static TributeRoomBlob after(TributeRoomBlob base, String... blocks) {
        return base.saved(snapshot(SIZE, blocks), "Sam", 20L, "hard");
    }

    /** A visit stood from {@code base} that left {@code blocks}, whose save failed. */
    private TributeRoomBlob visitThatDidNotSave(TributeRoomBlob base, String... blocks) {
        TributeRoomBlob left = after(base, blocks);
        TributeVisitCheckpoints.settle(records, PLAYER, null, TributeVisitSave.of(false, base, left));
        return left;
    }

    /** What a build on the train saves: {@code block} set at {@code x}, whatever else the room holds. */
    private boolean buildOnTheTrain(int x, String block) {
        CompoundTag delta = new CompoundTag();
        ListTag set = new ListTag();
        set.add(cell(x, block));
        delta.put("set", set);
        delta.put("del", new ListTag());
        return writes.edit(OWNER, "hard", b -> b.saved(TributeRoomLiveEdits.fold(b.snapshot(), delta), "Sam", 30L, "hard"));
    }

    private long keptCopies() throws IOException {
        Path dir = roomsDir.resolve(TributeRoomStore.REPLACED_DIR);
        if (!Files.isDirectory(dir)) return 0;
        try (Stream<Path> files = Files.list(dir)) {
            return files.count();
        }
    }

    private List<String> recordFiles() throws IOException {
        try (Stream<Path> files = Files.list(recordsDir)) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        }
    }

    private static TributeVisitRecord wholeVisit(TributeRoomBlob base, TributeRoomBlob left) {
        TributeVisitRecord.Visit visit = new TributeVisitRecord.Visit("world", "", "minecraft:overworld", 1, 2, 3, 0);
        return TributeVisitRecord.of(PLAYER, "hard", "slot", visit, new CompoundTag(), new ListTag(), new ListTag(),
            new ListTag(), new ListTag(), TributeVisitRoom.encode(base, left));
    }

    // ---- building on the train ----

    @Test
    @DisplayName("train: with nothing waiting an edit is saved as ever")
    void anEditWithNothingWaiting() throws IOException {
        assertTrue(TributeRoomStore.write(file(), room(4, "stone")));
        assertTrue(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("lamp", "stone"), blocks(onDisk()));
        assertEquals(5, onDisk().revision());
        assertEquals(0, keptCopies());
    }

    @Test
    @DisplayName("train: the room an earlier visit could not save goes in first, and the edit on top of it")
    void anEditLandsTheWaitingRoomFirst() throws IOException {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");

        assertTrue(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("gold", "lamp", "stone"), blocks(onDisk()));
        assertEquals(6, onDisk().revision(), "one save for the visit, one for the edit");
        assertFalse(records.hasAny(PLAYER));
        assertEquals(1, keptCopies(), "the room as the visit left it");

        assertTrue(buildOnTheTrain(6, "bell"));
        assertEquals(List.of("bell", "gold", "lamp", "stone"), blocks(onDisk()));
    }

    @Test
    @DisplayName("train: while the disk fails the edit is not saved and the room goes on waiting, then both land")
    void anEditWaitsWithTheRoom() {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");
        diskFails = true;
        assertFalse(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
        assertEquals(4, onDisk().revision());

        diskFails = false;
        assertTrue(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("gold", "lamp", "stone"), blocks(onDisk()));
    }

    @Test
    @DisplayName("train: where the edit and the visit changed one block the edit stays, and the visit's room is kept")
    void theEditWinsItsOwnBlock() throws IOException {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");
        assertTrue(buildOnTheTrain(1, "lamp"));
        assertEquals(List.of("lamp", "stone"), blocks(onDisk()));
        try (Stream<Path> kept = Files.list(roomsDir.resolve(TributeRoomStore.REPLACED_DIR))) {
            assertEquals(List.of("gold", "stone"), blocks(TributeRoomStore.readFile(kept.findFirst().orElseThrow()).orElseThrow()));
        }
    }

    @Test
    @DisplayName("train: a waiting room of another size goes on waiting, and is never put in this room's place")
    void aWaitingRoomOfAnotherSizeIsLeftAlone() {
        TributeRoomBlob small = TributeRoomBlob.initial(OWNER, "Sam", snapshot(new Vec3i(9, 7, 13), "template")).withKey("hard");
        TributeVisitCheckpoints.settle(records, PLAYER, null, TributeVisitSave.of(false, small,
            small.saved(snapshot(new Vec3i(9, 7, 13), "template", "gold"), "Sam", 20L, "hard")));
        assertTrue(TributeRoomStore.write(file(), room(4, "stone")));

        assertTrue(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("lamp", "stone"), blocks(onDisk()));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
    }

    @Test
    @DisplayName("train: a waiting room recorded by an older build, which does not say its size, goes in all the same")
    void anOlderRecordIsWritten() {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");
        TributeVisitRecord older = records.read(PLAYER, "hard").orElseThrow();
        older.tag().getCompound("room").remove("box");
        assertFalse(older.room().contains("box"));
        assertTrue(records.write(older));

        assertTrue(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("gold", "lamp", "stone"), blocks(onDisk()));
        assertFalse(records.hasAny(PLAYER));
    }

    @Test
    @DisplayName("train: a room file that can't be read now is not taken for gone; the record goes on waiting")
    void anUnreadableRoomKeepsTheRecordWaiting() throws IOException {
        visitThatDidNotSave(room(4, "stone"), "stone", "gold");
        Files.write(file(), new byte[]{1, 2, 3});
        assertFalse(buildOnTheTrain(5, "lamp"));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
        assertEquals(3, Files.size(file()));
    }

    // ---- a room put back or edited by an admin ----

    @Test
    @DisplayName("admin: the waiting room is on disk before the room is read, so it is what is kept and compared")
    void aRestoreReadsTheRoomWithTheWaitingOneIn() {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");
        assertEquals(Outcome.WRITTEN, writes.land(OWNER, "hard"));
        assertEquals(List.of("gold", "stone"), blocks(onDisk()));
        assertTrue(writes.replace(room(9, "clay")));
        assertEquals(List.of("clay"), blocks(onDisk()));
    }

    @Test
    @DisplayName("admin: a room that turned up waiting since the read is saved, and the one to put back is not")
    void aRestoreNeverGoesOverAWaitingRoom() {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");
        assertFalse(writes.replace(room(9, "clay")));
        assertEquals(List.of("gold", "stone"), blocks(onDisk()));

        visitThatDidNotSave(onDisk(), "stone", "gold", "bell");
        diskFails = true;
        assertFalse(writes.replace(room(9, "clay")));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
    }

    // ---- the end of a visit ----

    @Test
    @DisplayName("visit: its save lands as ever with nothing waiting")
    void aVisitSaves() {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        assertTrue(writes.visitAsync(base, after(base, "stone", "bell")).join());
        assertEquals(List.of("bell", "stone"), blocks(onDisk()));
        assertEquals(5, onDisk().revision());
    }

    @Test
    @DisplayName("visit: one stood without the waiting room puts what it changed on top of it")
    void aVisitGoesOnTopOfTheWaitingRoom() {
        TributeRoomBlob base = room(4, "stone", "dirt");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "dirt", "gold");
        assertTrue(writes.visitAsync(base, after(base, "stone", "", "", "bell")).join());
        assertEquals(List.of("bell", "gold", "stone"), blocks(onDisk()), "the dirt it took out is out");
        assertFalse(records.hasAny(PLAYER));
    }

    @Test
    @DisplayName("visit: when neither saves, both records are on disk, none written over the other")
    void twoVisitsThatDoNotSaveAreBothKept() throws IOException {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        visitThatDidNotSave(base, "stone", "gold");
        diskFails = true;
        assertFalse(writes.visitAsync(base, after(base, "stone", "bell")).join());
        visitThatDidNotSave(base, "stone", "bell");
        List<String> files = recordFiles();
        assertEquals(2, files.size(), files.toString());
        assertEquals(1, files.stream().filter(f -> f.endsWith(".unused")).count());
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
    }

    // ---- a visit cut short ----

    @Test
    @DisplayName("crash: the room goes back though something was saved on the train since")
    void aCrashedVisitGoesOverATrainEdit() throws IOException {
        TributeRoomBlob base = room(4, "stone");
        TributeVisitRecord record = wholeVisit(base, after(base, "stone", "gold"));
        assertTrue(records.write(record));
        assertTrue(TributeRoomStore.write(file(), base));
        assertTrue(buildOnTheTrain(5, "lamp"), "a whole visit's record is the login's, and holds nothing up");
        assertTrue(records.has(PLAYER, "hard"));

        assertTrue(writes.putBack(record));
        assertEquals(List.of("gold", "lamp", "stone"), blocks(onDisk()));
        assertEquals(1, keptCopies());
        assertTrue(writes.putBack(record), "twice does no more");
        assertEquals(6, onDisk().revision());
    }

    @Test
    @DisplayName("crash: a room that does not save is not said to be back")
    void aCrashedVisitThatDoesNotSave() {
        TributeRoomBlob base = room(4, "stone");
        assertTrue(TributeRoomStore.write(file(), base));
        diskFails = true;
        assertFalse(writes.putBack(wholeVisit(base, after(base, "stone", "gold"))));
        assertEquals(4, onDisk().revision());
    }

    @Test
    @DisplayName("crash: the room goes back at the size it was recorded at; one of another size is not built on")
    void aCrashedVisitIsMeasuredAgainstItsOwnRecord() throws IOException {
        Vec3i old = new Vec3i(9, 7, 13);
        TributeRoomBlob base = new TributeRoomBlob(OWNER, "Sam", snapshot(old, "stone"), 4, 10L, "hard");
        TributeVisitRecord record = wholeVisit(base, base.saved(snapshot(old, "stone", "gold"), "Sam", 20L, "hard"));
        assertTrue(TributeRoomStore.write(file(), base));
        assertTrue(writes.putBack(record));
        assertEquals(List.of("gold", "stone"), blocks(onDisk()));
        assertTrue(onDisk().matches(old));
        assertTrue(recordFiles().isEmpty());

        assertTrue(TributeRoomStore.write(file(), room(4, "clay")));
        assertTrue(writes.putBack(record), "what they carried does not wait for it");
        assertEquals(List.of("clay"), blocks(onDisk()));
        assertEquals(1, recordFiles().size(), "the room is kept aside");
    }

    @Test
    @DisplayName("crash: a room with nothing left to go on is kept aside once, without the items; one out of reach is tried again")
    void aCrashedVisitWhoseRoomIsGone() throws IOException {
        TributeRoomBlob base = room(4, "stone");
        TributeVisitRecord record = wholeVisit(base, after(base, "stone", "gold"));
        assertTrue(records.write(record));
        assertTrue(TributeRoomStore.write(file(), base));
        if (file().toFile().setReadable(false) && !Files.isReadable(file())) {
            assertFalse(writes.putBack(record), "out of reach");
            assertEquals(1, recordFiles().size());
        }
        assertTrue(file().toFile().setReadable(true));

        Files.delete(file());
        assertTrue(writes.putBack(record));
        assertTrue(writes.putBack(record), "a restore run again");
        List<String> files = recordFiles();
        assertEquals(2, files.size(), files.toString());
        String aside = files.stream().filter(f -> f.endsWith(".unused")).findFirst().orElseThrow();
        assertTrue(TributeVisitRecord.decode(net.minecraft.nbt.NbtIo.readCompressed(recordsDir.resolve(aside),
            net.minecraft.nbt.NbtAccounter.unlimitedHeap())).roomOnly());
        assertTrue(records.has(PLAYER, "hard"), "the visit's own record is the login's to take away");
        assertFalse(Files.exists(file()));
    }

    @Test
    @DisplayName("a room edited again and again while the disk fails is kept once")
    void failingTriesKeepOneCopy() throws IOException {
        TributeRoomBlob base = room(4, "stone");
        TributeVisitRecord record = wholeVisit(base, after(base, "stone", "gold"));
        assertTrue(TributeRoomStore.write(file(), room(5, "stone", "", "lamp")));
        diskFails = true;
        for (int login = 0; login < 5; login++) assertFalse(writes.putBack(record));
        assertEquals(1, keptCopies());
    }

    @Test
    @DisplayName("an owner's id reads back as the player it was made from")
    void ownersReadBack() {
        assertEquals(PLAYER, TributeRoomWrites.uuidOf(OWNER));
        assertNull(TributeRoomWrites.uuidOf("nobody"));
        assertNull(TributeRoomWrites.uuidOf("z".repeat(32)));
        assertEquals(Outcome.NONE, writes.land("nobody", "hard"));
        assertEquals(Optional.empty(), TributeRoomStore.readFile(file()));
    }
}
