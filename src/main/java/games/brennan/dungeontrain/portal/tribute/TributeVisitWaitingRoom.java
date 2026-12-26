package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Writes a room that is waiting in a record of the room alone ({@link TributeVisitRecord#roomOnly()}): a visit
 * ended as it should, but its room did not reach disk.
 *
 * <p>It is tried again at the player's next login, at the start of their next visit, and before anything else
 * writes their room's file ({@link TributeRoomWrites}): a player who stays on a server would otherwise die again
 * and stand the room from the file the first visit never reached, or build in the room on the train, and that
 * save would take the place of the one waiting. While it still does not save, no visit is stood from that file
 * and nothing is written to it.</p>
 *
 * <p>The file is measured against the room in the record, never against the world the player is in: the room is
 * the same one in a world whose carriages are too wide for it to stand in.</p>
 */
final class TributeVisitWaitingRoom {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * What became of the room waiting under a key.
     * {@code NONE}: no room was waiting. {@code WRITTEN}: it is on disk now. {@code LANDED}: the file already
     * holds what the visit changed. {@code UNUSABLE}: the room it builds on is gone or damaged; the record is
     * kept aside. {@code OTHER_SIZE}: the room there is not the size of the one it changes, so it is left waiting
     * for one that is. {@code FAILED}: it still does not save, the room it builds on or its record is out of reach,
     * or its record can't be taken away, and it still waits.
     */
    enum Outcome {
        NONE, WRITTEN, LANDED, UNUSABLE, OTHER_SIZE, FAILED;

        /** Whether the room file is not what the player last left, and may be on the next try. */
        boolean stillWaiting() {
            return this == FAILED;
        }
    }

    /** The room files. */
    interface Rooms {
        Optional<TributeRoomBlob> load(UUID owner, String key);

        /** Of a room that did not {@link #load}: whether it never will ({@link TributeRoomStore#lost}). */
        boolean lost(UUID owner, String key);

        /** True once {@code blob} is on disk. */
        boolean save(TributeRoomBlob blob);

        /** Keep a copy of the room there now ({@link TributeRoomStore#putAsideOnce}). False when it could not be kept. */
        boolean keep(String owner, String key);
    }

    /** For the room files' own thread, where waiting on a queued save would wait for ever. */
    static final Rooms ON_IO = new Rooms() {
        @Override public Optional<TributeRoomBlob> load(UUID owner, String key) {
            return TributeRoomStore.load(owner, key);
        }

        @Override public boolean lost(UUID owner, String key) {
            String id = TributeRoomStore.dashless(owner);
            return TributeRoomStore.lost(TributeRoomStore.fileFor(id, key), TributeRoomStore.legacyFileFor(id), key);
        }

        @Override public boolean save(TributeRoomBlob blob) {
            return TributeRoomStore.saveOnIo(blob);
        }

        @Override public boolean keep(String owner, String key) {
            return TributeRoomStore.putAsideOnce(TributeRoomStore.directory(), owner, key, System.currentTimeMillis());
        }
    };

    private TributeVisitWaitingRoom() {}

    /**
     * Write the room {@code player} has waiting in the record filed under {@code key}, if there is one.
     * Never throws: anything that goes wrong leaves the record where it is.
     *
     * <p>A file of another size than a room recorded whole counts as no room, as it did to the visit, which was
     * stood from the default; it is kept as it is replaced ({@link TributeRoomStore#keptBeforeFirstSave}).</p>
     */
    static Outcome write(TributeVisitRecordStore records, UUID player, String key, Rooms rooms) {
        try {
            TributeVisitRecord record = waiting(records, player, key);
            if (record == null) return Outcome.NONE;
            String roomKey = TributeVisitRoom.key(record.room(), key);
            Optional<TributeRoomBlob> there = rooms.load(player, roomKey);
            Optional<TributeRoomBlob> saved = there.filter(room -> TributeVisitRoom.sameBox(record.room(), room));
            if (saved.isEmpty() && !TributeVisitRoom.isWhole(record.room())) {
                if (there.isPresent()) return Outcome.OTHER_SIZE;
                if (!rooms.lost(player, roomKey)) return Outcome.FAILED;
            }
            return put(records, record, saved, rooms);
        } catch (RuntimeException e) {
            return failed(key, e);
        }
    }

    /**
     * {@link #write} for each of {@code keys}, in one go on the room files' IO thread: a disk that fails is tried
     * for over a second a room, which whoever asked is not held up for. Completes there with whether any of the
     * rooms is still to be saved.
     */
    static CompletableFuture<Boolean> writeAll(TributeVisitRecordStore records, UUID player, String who, List<String> keys, Rooms onIo) {
        if (keys.isEmpty()) return CompletableFuture.completedFuture(false);
        return TributeRoomStore.supplyIo(() -> {
            boolean stillWaiting = false;
            for (String key : keys) {
                Outcome outcome = write(records, player, key, onIo);
                LOGGER.info("[DungeonTrain] tribute visit: {}'s room under '{}', which did not save as a visit ended: {}", who, key, outcome);
                stillWaiting |= outcome.stillWaiting();
            }
            return stillWaiting;
        });
    }

    /**
     * {@link #write} for something else about to write the file. A file of another size is left to be written and
     * the record to wait; one that can't be read, for whatever reason, is not taken for gone.
     */
    static Outcome beforeWrite(TributeVisitRecordStore records, UUID player, String key, Rooms rooms) {
        try {
            TributeVisitRecord record = waiting(records, player, key);
            if (record == null) return Outcome.NONE;
            Optional<TributeRoomBlob> saved = rooms.load(player, TributeVisitRoom.key(record.room(), key));
            if (saved.isPresent() && !TributeVisitRoom.sameBox(record.room(), saved.get())) return Outcome.NONE;
            if (saved.isEmpty() && !TributeVisitRoom.isWhole(record.room())) return Outcome.FAILED;
            return put(records, record, saved, rooms);
        } catch (RuntimeException e) {
            return failed(key, e);
        }
    }

    /**
     * The record of a room alone under {@code key}. A whole visit's is the login's to put back (TributeVisitRestore),
     * never this. Throws when it can't be read right now: it may be a room, so nothing is to be written ahead of it.
     */
    @Nullable
    private static TributeVisitRecord waiting(TributeVisitRecordStore records, UUID player, String key) {
        TributeVisitRecordStore.Look there = records.look(player, key);
        if (there.outOfReach()) throw new IllegalStateException("the record waiting there can't be read right now");
        return there.found().filter(TributeVisitRecord::roomOnly).orElse(null);
    }

    private static Outcome put(TributeVisitRecordStore records, TributeVisitRecord record, Optional<TributeRoomBlob> saved, Rooms rooms) {
        TributeRoomBlob room = TributeVisitRoom.restored(record.room(), saved, System.currentTimeMillis()).orElse(null);
        if (room == null) {
            if (TributeVisitRoom.landed(record.room(), saved)) return settled(records, record, Outcome.LANDED);
            records.setAside(record.player(), record.key(), "the room it builds on is gone");
            return Outcome.UNUSABLE;
        }
        // Saved since by something that never knew of this room: what it holds is kept before it is built over.
        if (TributeVisitRoom.movedOn(record.room(), saved) && !rooms.keep(room.owner(), room.difficulty())) return Outcome.FAILED;
        return rooms.save(room) ? settled(records, record, Outcome.WRITTEN) : Outcome.FAILED;
    }

    /** Left behind, the record would be laid over whatever is saved next: so nothing is, until it is gone. */
    private static Outcome settled(TributeVisitRecordStore records, TributeVisitRecord record, Outcome outcome) {
        return records.delete(record.player(), record.key()) ? outcome : Outcome.FAILED;
    }

    private static Outcome failed(String key, RuntimeException e) {
        LOGGER.warn("[DungeonTrain] tribute visit: could not write the room waiting under '{}'; its record is kept", key, e);
        return Outcome.FAILED;
    }
}
