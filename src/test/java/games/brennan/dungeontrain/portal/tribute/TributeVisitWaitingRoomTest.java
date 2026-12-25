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
import java.util.function.BiPredicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A room whose save failed waits in a record of the room alone. It is written at the next login and before
 * the next visit reads the room, and nothing short of being on disk takes its record away.
 */
class TributeVisitWaitingRoomTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-0000000000aa");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-0000000000bb");
    private static final String OWNER = TributeRoomStore.dashless(PLAYER);
    private static final long[] NO_WAIT = {1L, 1L, 1L};
    private static final Vec3i SIZE = new Vec3i(11, 7, 13);
    /** A room of another size than {@link #SIZE}: what the template was, or is. */
    private static final Vec3i OTHER_SIZE = new Vec3i(9, 7, 13);
    private static final BiPredicate<Path, TributeRoomBlob> DISK_FAILS = (file, blob) -> false;

    @TempDir
    Path roomsDir;
    @TempDir
    Path recordsDir;
    private TributeVisitRecordStore records;

    @BeforeEach
    void setUp() {
        records = new TributeVisitRecordStore(recordsDir);
    }

    // ---- helpers ----

    private static CompoundTag snapshot(Vec3i size, String... blocks) {
        ListTag cells = new ListTag();
        for (int i = 0; i < blocks.length; i++) {
            CompoundTag cell = new CompoundTag();
            cell.put("p", new IntArrayTag(new int[]{i, 0, 0}));
            cell.put("s", StringTag.valueOf(blocks[i]));
            cells.add(cell);
        }
        CompoundTag snap = new CompoundTag();
        snap.putInt("v", 2);
        snap.putInt("l", size.getX());
        snap.putInt("h", size.getY());
        snap.putInt("w", size.getZ());
        snap.put("cells", cells);
        snap.put("ents", new ListTag());
        return snap;
    }

    private static List<String> blocks(TributeRoomBlob room) {
        return room.snapshot().getList("cells", Tag.TAG_COMPOUND).stream().map(c -> ((CompoundTag) c).getString("s")).toList();
    }

    private static TributeRoomBlob room(int revision, String key, String... blocks) {
        return new TributeRoomBlob(OWNER, "Sam", snapshot(SIZE, blocks), revision, 10L, key);
    }

    private Path file(String key) {
        return roomsDir.resolve(OWNER + "." + key + ".nbt");
    }

    /** The room files in {@link #roomsDir}, on a disk that writes with {@code writer}. */
    private TributeVisitWaitingRoom.Rooms rooms(BiPredicate<Path, TributeRoomBlob> writer) {
        return new TributeVisitWaitingRoom.Rooms() {
            @Override public Optional<TributeRoomBlob> load(UUID owner, String key) {
                String id = TributeRoomStore.dashless(owner);
                return TributeRoomStore.loadByOwner(roomsDir.resolve(id + "." + key + ".nbt"), roomsDir.resolve(id + ".nbt"), key);
            }

            @Override public boolean lost(UUID owner, String key) {
                String id = TributeRoomStore.dashless(owner);
                return TributeRoomStore.lost(roomsDir.resolve(id + "." + key + ".nbt"), roomsDir.resolve(id + ".nbt"), key);
            }

            @Override public boolean save(TributeRoomBlob blob) {
                return TributeRoomStore.saveOnIo(file(blob.difficulty()), blob, NO_WAIT, writer);
            }

            @Override public boolean keep(String owner, String key) {
                return TributeRoomStore.putAsideOnce(roomsDir, owner, key, 1L);
            }
        };
    }

    private TributeVisitWaitingRoom.Rooms disk() {
        return rooms(TributeRoomStore::write);
    }

    private Optional<TributeRoomBlob> onDisk(String key) {
        return TributeRoomStore.readFile(file(key));
    }

    /** A visit stood from {@code base} that left {@code blocks} and whose save failed: what its end leaves on disk. */
    private TributeRoomBlob visitThatDidNotSave(TributeRoomBlob base, String... blocks) {
        TributeRoomBlob left = base.saved(snapshot(SIZE, blocks), "Sam", 20L, base.difficulty());
        TributeVisitCheckpoints.settle(records, PLAYER, null, TributeVisitSave.of(false, base, left));
        return left;
    }

    private static TributeVisitRecord wholeVisit(String key) {
        TributeVisitRecord.Visit visit = new TributeVisitRecord.Visit("world", "", "minecraft:overworld", 1, 2, 3, 0);
        return TributeVisitRecord.of(PLAYER, key, "survival|" + key, visit, new CompoundTag(), new ListTag(),
            new ListTag(), new ListTag(), new ListTag(), TributeVisitRoom.encode(room(4, key, "stone"), room(5, key, "stone")));
    }

    private List<String> recordFiles() throws IOException {
        try (Stream<Path> files = Files.list(recordsDir)) {
            return files.map(f -> f.getFileName().toString()).sorted().toList();
        }
    }

    // ---- the login ----

    @Test
    @DisplayName("login: a waiting room is written, and its record goes only then")
    void loginWritesTheWaitingRoom() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));

        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        TributeRoomBlob now = onDisk("hard").orElseThrow();
        assertEquals(List.of("stone", "gold"), blocks(now));
        assertEquals(5, now.revision());
        assertFalse(records.hasAny(PLAYER));
        assertEquals(Outcome.NONE, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()), "nothing waits any more");
    }

    @Test
    @DisplayName("login: a room that still does not save keeps its record, however often it is tried")
    void aRetryThatFailsKeepsTheRecord() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");

        for (int login = 0; login < 3; login++) {
            Outcome outcome = TributeVisitWaitingRoom.write(records, PLAYER, "hard", rooms(DISK_FAILS));
            assertEquals(Outcome.FAILED, outcome);
            assertTrue(outcome.stillWaiting());
        }
        assertTrue(records.read(PLAYER, "hard").orElseThrow().roomOnly());
        assertEquals(List.of("stone"), blocks(onDisk("hard").orElseThrow()));

        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()), "the disk is back");
        assertEquals(List.of("stone", "gold"), blocks(onDisk("hard").orElseThrow()));
    }

    @Test
    @DisplayName("a save that landed after all leaves nothing to write")
    void aSaveThatLandedSinceSettlesTheRecord() {
        TributeRoomBlob base = room(4, "hard", "stone");
        TributeRoomBlob left = visitThatDidNotSave(base, "stone", "gold");
        assertTrue(TributeRoomStore.write(file("hard"), left));

        assertEquals(Outcome.LANDED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", rooms(DISK_FAILS)));
        assertFalse(records.hasAny(PLAYER));
        assertEquals(5, onDisk("hard").orElseThrow().revision());
    }

    // ---- the next visit, with no login between (a dedicated server) ----

    @Test
    @DisplayName("second visit: the waiting room is written before the room is read, so the visit stands from it")
    void theNextVisitStandsFromTheWaitingRoom() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");

        // What standing a room does on the IO thread: the waiting room, then the read.
        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        TributeRoomBlob stood = disk().load(PLAYER, "hard").orElseThrow();
        assertEquals(List.of("stone", "gold"), blocks(stood), "the first visit's build is in the room the second stands from");

        // The second visit's record, then its save: neither has anything to wipe.
        assertTrue(records.write(wholeVisit("hard")));
        TributeRoomBlob second = stood.saved(snapshot(SIZE, "stone", "gold", "lamp"), "Sam", 30L, "hard");
        assertTrue(disk().save(second));
        assertEquals(List.of("stone", "gold", "lamp"), blocks(onDisk("hard").orElseThrow()));
    }

    @Test
    @DisplayName("second visit, control: read without that step, the visit stands from the old file and its record wipes the waiting one")
    void withoutThatStepTheWaitingRoomIsLost() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");

        TributeRoomBlob stood = disk().load(PLAYER, "hard").orElseThrow();
        assertEquals(List.of("stone"), blocks(stood));
        assertTrue(records.write(wholeVisit("hard")));
        assertTrue(records.roomOnlyKeys(PLAYER).isEmpty(), "this is the loss the step is there to stop");
    }

    @Test
    @DisplayName("second visit: while the waiting room does not save, its record is still there to stop the visit")
    void aVisitIsNotStoodOverARoomThatStillWaits() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");

        assertTrue(TributeVisitWaitingRoom.write(records, PLAYER, "hard", rooms(DISK_FAILS)).stillWaiting());
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
    }

    @Test
    @DisplayName("a disk that throws is a failed try, never a lost record")
    void anErrorKeepsTheRecord() {
        TributeRoomBlob base = room(4, "hard", "stone");
        visitThatDidNotSave(base, "stone", "gold");
        TributeVisitWaitingRoom.Rooms broken = new TributeVisitWaitingRoom.Rooms() {
            @Override public Optional<TributeRoomBlob> load(UUID owner, String key) {
                throw new IllegalStateException("disk gone");
            }

            @Override public boolean lost(UUID owner, String key) {
                return true;
            }

            @Override public boolean save(TributeRoomBlob blob) {
                return false;
            }

            @Override public boolean keep(String owner, String key) {
                return false;
            }
        };
        assertEquals(Outcome.FAILED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", broken));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
    }

    // ---- a file that moved on ----

    @Test
    @DisplayName("a newer save that never knew of the visit is not taken for it: the visit's changes are laid over it")
    void aNewerSaveWithoutTheChangesIsNotTheVisits() throws IOException {
        TributeRoomBlob base = room(4, "hard", "stone", "dirt");
        visitThatDidNotSave(base, "gold", "dirt");
        // An older build's save on the train: a lamp, on the room as it stood before the visit.
        assertTrue(TributeRoomStore.write(file("hard"), base.saved(snapshot(SIZE, "stone", "dirt", "lamp"), "Sam", 30L, "hard")));

        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        TributeRoomBlob now = onDisk("hard").orElseThrow();
        assertEquals(List.of("gold", "dirt", "lamp"), blocks(now), "both are in it");
        assertEquals(6, now.revision());
        assertFalse(records.hasAny(PLAYER));
        try (Stream<Path> kept = Files.list(roomsDir.resolve(TributeRoomStore.REPLACED_DIR))) {
            assertEquals(1, kept.count(), "the room it was laid over is kept");
        }
    }

    @Test
    @DisplayName("a record that can't be taken away still waits, though its room is on disk")
    void aRecordThatStaysStillWaits() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");
        org.junit.jupiter.api.Assumptions.assumeTrue(recordsDir.toFile().setWritable(false));
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isWritable(recordsDir));
            assertEquals(Outcome.FAILED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
            assertEquals(Outcome.FAILED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        } finally {
            assertTrue(recordsDir.toFile().setWritable(true));
        }
        assertEquals(5, onDisk("hard").orElseThrow().revision(), "written once, not again and again");
        assertEquals(Outcome.LANDED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
    }

    // ---- (a) a room file of another size ----

    @Test
    @DisplayName("a room file of another size counts as no room, as it did to the visit: the room is written and that file kept")
    void aWrongSizeFileIsNotTheRoomTheRecordBuildsOn() throws IOException {
        Vec3i old = new Vec3i(9, 7, 13);
        assertTrue(TributeRoomStore.write(file("hard"), new TributeRoomBlob(OWNER, "Sam", snapshot(old, "old room"), 3, 10L, "hard")));
        // Stood from the default, because the file did not fit.
        TributeRoomBlob base = TributeRoomBlob.initial(OWNER, "Sam", snapshot(SIZE, "template")).withKey("hard");
        visitThatDidNotSave(base, "template", "gold");

        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        TributeRoomBlob now = onDisk("hard").orElseThrow();
        assertEquals(List.of("template", "gold"), blocks(now));
        assertTrue(now.matches(SIZE));
        assertFalse(records.hasAny(PLAYER));
        try (Stream<Path> kept = Files.list(roomsDir.resolve(TributeRoomStore.REPLACED_DIR))) {
            assertEquals(1, kept.count(), "the file it took the place of is kept");
        }
    }

    @Test
    @DisplayName("a record whose room file is gone is kept aside, never deleted")
    void aRecordWhoseBaseIsGoneIsSetAside() throws IOException {
        visitThatDidNotSave(room(4, "hard", "stone"), "stone", "gold");

        assertEquals(Outcome.UNUSABLE, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        assertFalse(records.hasAny(PLAYER), "it is not tried again");
        List<String> files = recordFiles();
        assertEquals(1, files.size());
        assertTrue(files.get(0).endsWith(".unused"), files.toString());
        assertTrue(onDisk("hard").isEmpty());
    }

    @Test
    @DisplayName("a file of another size than the room the record changes: the record waits, and nothing is written")
    void aRecordOfAnotherSizeGoesOnWaiting() throws IOException {
        TributeRoomBlob base = new TributeRoomBlob(OWNER, "Sam", snapshot(OTHER_SIZE, "stone"), 4, 10L, "hard");
        TributeVisitCheckpoints.settle(records, PLAYER, null, TributeVisitSave.of(false, base,
            base.saved(snapshot(OTHER_SIZE, "stone", "gold"), "Sam", 20L, "hard")));
        assertTrue(TributeRoomStore.write(file("hard"), room(4, "hard", "clay")));

        for (int login = 0; login < 2; login++) {
            assertEquals(Outcome.OTHER_SIZE, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        }
        assertEquals(List.of("clay"), blocks(onDisk("hard").orElseThrow()));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));

        assertTrue(TributeRoomStore.write(file("hard"), base), "the room it changes is back");
        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        assertEquals(List.of("stone", "gold"), blocks(onDisk("hard").orElseThrow()));
    }

    @Test
    @DisplayName("a room is written at the size it was recorded at, whichever that is")
    void aRoomIsMeasuredAgainstItsOwnRecord() {
        for (Vec3i size : List.of(SIZE, OTHER_SIZE)) {
            TributeRoomBlob base = new TributeRoomBlob(OWNER, "Sam", snapshot(size, "stone"), 4, 10L, "hard");
            assertTrue(TributeRoomStore.write(file("hard"), base));
            TributeVisitCheckpoints.settle(records, PLAYER, null, TributeVisitSave.of(false, base,
                base.saved(snapshot(size, "stone", "gold"), "Sam", 20L, "hard")));
            assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
            assertEquals(List.of("stone", "gold"), blocks(onDisk("hard").orElseThrow()));
            assertTrue(onDisk("hard").orElseThrow().matches(size));
        }
    }

    @Test
    @DisplayName("a record from an older build, which does not say its size, goes on the file as it is")
    void anOlderRecordIsWritten() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");
        TributeVisitRecord older = records.read(PLAYER, "hard").orElseThrow();
        older.tag().getCompound("room").remove("box");
        assertTrue(records.write(older));
        assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        assertEquals(List.of("stone", "gold"), blocks(onDisk("hard").orElseThrow()));
    }

    @Test
    @DisplayName("a room file that is there but out of reach is waited for, a damaged one is not")
    void outOfReachIsNotGone() throws IOException {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        visitThatDidNotSave(base, "stone", "gold");
        org.junit.jupiter.api.Assumptions.assumeTrue(file("hard").toFile().setReadable(false));
        try {
            org.junit.jupiter.api.Assumptions.assumeFalse(Files.isReadable(file("hard")));
            assertEquals(Outcome.FAILED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
            assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
        } finally {
            assertTrue(file("hard").toFile().setReadable(true));
        }
        Files.write(file("hard"), new byte[]{1, 2, 3});
        assertEquals(Outcome.UNUSABLE, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        assertTrue(recordFiles().get(0).endsWith(".unused"));
    }

    @Test
    @DisplayName("a disk that goes on failing leaves one copy of the room to be replaced, not one a try")
    void failingTriesKeepOneCopy() throws IOException {
        assertTrue(TributeRoomStore.write(file("hard"), new TributeRoomBlob(OWNER, "Sam", snapshot(OTHER_SIZE, "old room"), 3, 10L, "hard")));
        visitThatDidNotSave(TributeRoomBlob.initial(OWNER, "Sam", snapshot(SIZE, "template")).withKey("hard"), "template", "gold");
        for (int login = 0; login < 5; login++) {
            assertEquals(Outcome.FAILED, TributeVisitWaitingRoom.write(records, PLAYER, "hard", rooms(DISK_FAILS)));
        }
        try (Stream<Path> kept = Files.list(roomsDir.resolve(TributeRoomStore.REPLACED_DIR))) {
            assertEquals(1, kept.count());
        }
    }

    @Test
    @DisplayName("login: however many rooms wait on a disk that hangs, whoever asked is not held up")
    void loginIsNotHeldUp() throws Exception {
        java.util.concurrent.CountDownLatch hung = new java.util.concurrent.CountDownLatch(1);
        List<String> keys = List.of("easy", "hard");
        for (String key : keys) {
            TributeRoomBlob base = room(4, key, "stone");
            assertTrue(TributeRoomStore.write(file(key), base));
            visitThatDidNotSave(base, "stone", "gold");
        }
        java.util.concurrent.CompletableFuture<Boolean> writing = TributeVisitWaitingRoom.writeAll(records, PLAYER, "Sam", keys,
            rooms((file, blob) -> {
                try {
                    hung.await();
                } catch (InterruptedException e) {
                    return false;
                }
                return blob.difficulty().equals("easy") && TributeRoomStore.write(file, blob);
            }));
        assertFalse(writing.isDone(), "returned while the disk still hangs");
        hung.countDown();
        assertTrue(writing.get(10, java.util.concurrent.TimeUnit.SECONDS), "one still waits");
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
        assertEquals(List.of("stone", "gold"), blocks(onDisk("easy").orElseThrow()));
        assertFalse(TributeVisitWaitingRoom.writeAll(records, PLAYER, "Sam", keys, disk()).get(10, java.util.concurrent.TimeUnit.SECONDS));
        assertFalse(records.hasAny(PLAYER));
    }

    // ---- (b) Free Play turned on mid-visit ----

    @Test
    @DisplayName("a room waiting under the key its visit began with is found whatever the player's key is now")
    void aRoomWaitsUnderTheKeyItsVisitBeganWith() {
        TributeRoomBlob base = room(4, "hard", "stone");
        assertTrue(TributeRoomStore.write(file("hard"), base));
        // The visit turned Free Play: its last record is under the new key, its room still the hard one.
        TributeVisitRecord last = wholeVisit(TributeRoomKeys.FREE_PLAY);
        assertTrue(records.write(last));
        TributeRoomBlob left = base.saved(snapshot(SIZE, "stone", "gold"), "Sam", 20L, "hard");
        TributeVisitCheckpoints.settle(records, PLAYER, last, TributeVisitSave.of(false, base, left));

        assertFalse(records.has(PLAYER, TributeRoomKeys.FREE_PLAY));
        assertEquals(List.of("hard"), records.roomOnlyKeys(PLAYER));
        for (String key : records.roomOnlyKeys(PLAYER)) {
            assertEquals(Outcome.WRITTEN, TributeVisitWaitingRoom.write(records, PLAYER, key, disk()));
        }
        assertEquals(List.of("stone", "gold"), blocks(onDisk("hard").orElseThrow()));
        assertTrue(onDisk(TributeRoomKeys.FREE_PLAY).isEmpty(), "never on the Free Play room's file");
    }

    @Test
    @DisplayName("only records of a room alone, and only this player's, are listed")
    void onlyRoomOnlyRecordsOfThisPlayerAreListed() {
        visitThatDidNotSave(room(4, "hard", "stone"), "stone", "gold");
        visitThatDidNotSave(room(2, "easy", "stone"), "stone", "iron");
        assertTrue(records.write(wholeVisit("normal")));
        TributeRoomBlob theirs = new TributeRoomBlob(TributeRoomStore.dashless(OTHER), "Ann", snapshot(SIZE, "stone"), 1, 10L, "peaceful");
        TributeVisitCheckpoints.settle(records, OTHER, null,
            TributeVisitSave.of(false, theirs, theirs.saved(snapshot(SIZE, "clay"), "Ann", 20L, "peaceful")));

        assertEquals(List.of("easy", "hard"), records.roomOnlyKeys(PLAYER));
        assertEquals(List.of("peaceful"), records.roomOnlyKeys(OTHER));
    }

    @Test
    @DisplayName("a whole visit's record is the login's to put back, and is left alone")
    void aWholeVisitRecordIsLeftAlone() {
        assertTrue(records.write(wholeVisit("hard")));
        assertEquals(Outcome.NONE, TributeVisitWaitingRoom.write(records, PLAYER, "hard", disk()));
        assertTrue(records.has(PLAYER, "hard"));
        assertTrue(onDisk("hard").isEmpty());
    }

    // ---- (c) a visit cut short after its key changed ----

    @Test
    @DisplayName("a visit that is stood again is stood under its room's key, not the player's of today")
    void aResumedVisitStandsUnderItsRoomsKey() {
        assertEquals("hard", TributeRoomVisitService.resumeKey(wholeVisit("hard")));
        TributeVisitRecord.Visit visit = new TributeVisitRecord.Visit("world", "", "minecraft:overworld", 1, 2, 3, 0);
        TributeVisitRecord turnedFreePlay = TributeVisitRecord.of(PLAYER, TributeRoomKeys.FREE_PLAY, "slot", visit, new CompoundTag(),
            new ListTag(), new ListTag(), new ListTag(), new ListTag(), TributeVisitRoom.encode(room(4, "hard", "stone"), room(5, "hard", "gold")));
        assertEquals("hard", TributeRoomVisitService.resumeKey(turnedFreePlay));
        TributeVisitRecord older = TributeVisitRecord.of(PLAYER, "easy", "slot", visit, new CompoundTag(),
            new ListTag(), new ListTag(), new ListTag(), new ListTag(), new CompoundTag());
        assertEquals("easy", TributeRoomVisitService.resumeKey(older), "a record from before rooms named their key");
    }
}
