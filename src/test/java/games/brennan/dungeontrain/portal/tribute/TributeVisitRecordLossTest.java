package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.*;

/** A record waiting on disk outlives a later visit, and a moment in which its file can't be opened. */
class TributeVisitRecordLossTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final String FREE_PLAY = TributeRoomKeys.FREE_PLAY;

    @TempDir
    Path dir;

    private static TributeVisitRecord visit(String world, String key) {
        TributeVisitRecord.Visit at = new TributeVisitRecord.Visit(world, "save-" + world, "minecraft:overworld", 1, 2, 3, 0);
        return TributeVisitRecord.of(PLAYER, key, "slot", at, new CompoundTag(), new ListTag(), new ListTag(),
            new ListTag(), new ListTag(), new CompoundTag());
    }

    private boolean kept(TributeVisitRecord record) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                if (net.minecraft.nbt.NbtIo.readCompressed(f, net.minecraft.nbt.NbtAccounter.unlimitedHeap())
                    .getString("id").equals(record.id())) return true;
            }
        }
        return false;
    }

    /** Skipped where a file can't be shut: Windows, or running as root. */
    private static void lock(Path file) throws IOException {
        assumeTrue(Files.getFileStore(file).supportsFileAttributeView("posix"));
        Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("---------"));
        assumeFalse(Files.isReadable(file));
    }

    private void unlockAll() throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-------"));
        }
    }

    private Path file(String key) {
        return dir.resolve(PLAYER + "." + key + ".nbt");
    }

    private long files(String suffix) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(f -> f.getFileName().toString().endsWith(suffix)).count();
        }
    }

    private static ListTag items(String id) {
        CompoundTag item = new CompoundTag();
        item.putString("id", id);
        ListTag list = new ListTag();
        list.add(item);
        return list;
    }

    @Test
    @DisplayName("control: no key change, an earlier Free Play visit's record stays")
    void control() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", FREE_PLAY);
        records.write(earlier);
        TributeVisitRecord first = visit("now", "easy");
        TributeVisitCheckpoints.record(records, null, first);
        TributeVisitCheckpoints.record(records, first, visit("now", "easy"));
        TributeVisitCheckpoints.settle(records, PLAYER, first, null);
        assertTrue(kept(earlier));
    }

    @Test
    @DisplayName("an earlier visit's whole record outlives a visit that turns Free Play")
    void whole() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", FREE_PLAY);
        records.write(earlier);
        TributeVisitRecord easy = visit("now", "easy");
        TributeVisitCheckpoints.record(records, null, easy);
        TributeVisitRecord freePlay = visit("now", FREE_PLAY);
        TributeVisitCheckpoints.record(records, easy, freePlay);
        TributeVisitCheckpoints.settle(records, PLAYER, freePlay, null);
        assertTrue(kept(earlier));
    }

    @Test
    @DisplayName("it is put back under its own name, marked as having waited, and still counts as holding its world's items")
    void wholeComesBack() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", FREE_PLAY);
        records.write(earlier);
        TributeVisitRecord now = visit("now", FREE_PLAY);
        assertTrue(TributeVisitCheckpoints.record(records, visit("now", "easy"), now));
        assertEquals(now.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
        assertTrue(records.holdsItemsFrom(PLAYER, "before"));
        assertEquals(java.util.Set.of("save-before", "save-now"), records.crashedLevelIds());

        TributeVisitCheckpoints.settle(records, PLAYER, now, null);
        TributeVisitRecord back = records.read(PLAYER, FREE_PLAY).orElseThrow();
        assertEquals(earlier.id(), back.id());
        assertTrue(back.waited());
        assertEquals(0, files(".waiting"));
        assertFalse(records.holdsItemsFrom(PLAYER, "now"));
    }

    @Test
    @DisplayName("a visit that starts where another visit's record waits keeps it too")
    void startsThere() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", "easy");
        records.write(earlier);
        TributeVisitRecord now = visit("now", "easy");
        assertTrue(TributeVisitCheckpoints.record(records, null, now));
        TributeVisitCheckpoints.settle(records, PLAYER, now, null);
        assertEquals(earlier.id(), records.read(PLAYER, "easy").orElseThrow().id());
    }

    @Test
    @DisplayName("a room and two whole visits all wait; the room is first back, then each visit")
    void allWait() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord room = TributeVisitRecord.roomOnly(PLAYER, FREE_PLAY, new CompoundTag());
        records.write(room);
        for (String world : List.of("one", "two", "three")) {
            assertTrue(records.makeWay(visit(world, FREE_PLAY)));
            records.write(visit(world, FREE_PLAY));
        }
        assertEquals(3, files(".waiting"));
        records.delete(PLAYER, FREE_PLAY);
        records.bringBack(PLAYER);
        assertEquals(room.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
        for (int left = 1; left >= 0; left--) {
            records.delete(PLAYER, FREE_PLAY);
            records.bringBack(PLAYER);
            assertFalse(records.read(PLAYER, FREE_PLAY).orElseThrow().roomOnly());
            assertEquals(left, files(".waiting"));
        }
        assertEquals(0, files(".unused"));
    }

    @Test
    @DisplayName("a crash after the record is marked and before it is moved: it is where it was")
    void markedNotMoved() {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", FREE_PLAY);
        records.write(earlier.withWaited(true));
        records.bringBack(PLAYER);
        assertEquals(earlier.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
        assertTrue(records.makeWay(visit("now", FREE_PLAY)));
        records.bringBack(PLAYER);
        assertEquals(earlier.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
    }

    @Test
    @DisplayName("the ended visit's room does not save where another visit's record is: both stay")
    void roomNextToWhole() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", "hard");
        records.write(earlier);
        TributeRoomBlob base = new TributeRoomBlob(TributeRoomStore.dashless(PLAYER), "Sam", new CompoundTag(), 1, 10L, "hard");
        TributeVisitCheckpoints.settle(records, PLAYER, visit("now", FREE_PLAY), TributeVisitSave.of(false, base, base));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
        assertTrue(kept(earlier));
    }

    @Test
    @DisplayName("a record that waited: a Tribute Chest used since stands, one that was not is the record's")
    void tributeChestSince() {
        TributeVisitRecord record = visit("before", FREE_PLAY).withTributeChest(items("then"));
        assertSame(record, TributeVisitRestore.withKnownTribute(record, () -> items("since")), "it never waited");
        TributeVisitRecord used = TributeVisitRestore.withKnownTribute(record.withWaited(true), () -> items("since"));
        assertEquals(items("since"), used.tributeChest());
        assertFalse(used.waited(), "a restore cut short goes on from the record, and adds nothing twice");
        assertSame(used, TributeVisitRestore.withKnownTribute(used, () -> items("since and carried")));
        assertEquals(items("then"), TributeVisitRestore.withKnownTribute(record.withWaited(true), () -> items("then")).tributeChest());
        assertNull(TributeVisitRestore.withKnownTribute(record.withWaited(true), () -> null), "not while the chest can't be read");
    }

    @Test
    @DisplayName("a damaged record is still set aside, and does not stop a visit")
    void damaged() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        Files.writeString(file("easy"), "not a record");
        TributeVisitRecord now = visit("now", "easy");
        assertTrue(TributeVisitCheckpoints.record(records, null, now));
        assertEquals(now.id(), records.read(PLAYER, "easy").orElseThrow().id());
        assertEquals(1, files(".unused"));
    }

    @Test
    @DisplayName("a waiting room whose record can't be opened just then is not written over; the next checkpoint moves it")
    void lockedRoom() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord room = TributeVisitRecord.roomOnly(PLAYER, FREE_PLAY, new CompoundTag());
        records.write(room);
        TributeVisitRecord easy = visit("now", "easy");
        TributeVisitCheckpoints.record(records, null, easy);
        lock(file(FREE_PLAY));
        TributeVisitRecord freePlay = visit("now", FREE_PLAY);
        assertFalse(TributeVisitCheckpoints.record(records, easy, freePlay));
        unlockAll();
        assertTrue(kept(room));
        assertTrue(kept(easy), "until then the visit's last record stands");
        assertTrue(TributeVisitCheckpoints.record(records, easy, freePlay));
        assertTrue(kept(room));
        assertEquals(freePlay.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
        assertFalse(kept(easy));
    }

    @Test
    @DisplayName("a record that can't be moved is not written over")
    void cannotMove() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        TributeVisitRecord earlier = visit("before", FREE_PLAY).withWaited(true);
        records.write(earlier);
        // A folder with something in it, where the record would be moved to.
        Files.createDirectories(dir.resolve(PLAYER + "." + FREE_PLAY + "." + earlier.id() + ".visit.waiting").resolve("in the way"));
        assertFalse(TributeVisitCheckpoints.record(records, null, visit("now", FREE_PLAY)));
        assertEquals(earlier.id(), records.read(PLAYER, FREE_PLAY).orElseThrow().id());
    }

    @Test
    @DisplayName("a record that can't be opened for a moment is still there to read after, and no room is written ahead of it")
    void lockedRead() throws IOException {
        TributeVisitRecordStore records = new TributeVisitRecordStore(dir);
        records.write(visit("before", "easy"));
        lock(file("easy"));
        assertTrue(records.look(PLAYER, "easy").outOfReach());
        assertEquals(TributeVisitWaitingRoom.Outcome.FAILED,
            TributeVisitWaitingRoom.beforeWrite(records, PLAYER, "easy", TributeVisitWaitingRoom.ON_IO));
        unlockAll();
        assertTrue(records.read(PLAYER, "easy").isPresent());
    }
}
