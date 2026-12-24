package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Writes a room that is waiting in a record of the room alone ({@link TributeVisitRecord#roomOnly()}): a visit
 * ended as it should, but its room did not reach disk.
 *
 * <p>Two moments try it again. The player's next login, and the start of their next visit: a player who stays
 * on a server and dies again would otherwise stand the room from the file the first visit never reached, and
 * that visit's own record and save would take the place of the one waiting. So the waiting room is written
 * before the room is read, and while it still does not save, no visit is stood from that file.</p>
 */
final class TributeVisitWaitingRoom {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * What became of the room waiting under a key.
     * {@code NONE}: no room was waiting. {@code WRITTEN}: it is on disk now. {@code LANDED}: a save since the
     * record was made already holds it. {@code UNUSABLE}: the room it builds on is gone; the record is kept
     * aside. {@code FAILED}: it still does not save, and still waits.
     */
    enum Outcome {
        NONE, WRITTEN, LANDED, UNUSABLE, FAILED;

        /** Whether the room file is not what the player last left. */
        boolean stillWaiting() {
            return this == FAILED;
        }
    }

    /** The room files, as the caller's thread may use them. */
    interface Rooms {
        Optional<TributeRoomBlob> load(UUID owner, String key);

        /** True once {@code blob} is on disk. */
        boolean save(TributeRoomBlob blob);
    }

    /** For the server thread: the save is queued and waited for. */
    static final Rooms FROM_SERVER = new Rooms() {
        @Override public Optional<TributeRoomBlob> load(UUID owner, String key) {
            return TributeRoomStore.load(owner, key);
        }

        @Override public boolean save(TributeRoomBlob blob) {
            return TributeRoomStore.saveAsync(blob).join();
        }
    };

    /** For the room files' own thread, where waiting on a queued save would wait for ever. */
    static final Rooms ON_IO = new Rooms() {
        @Override public Optional<TributeRoomBlob> load(UUID owner, String key) {
            return TributeRoomStore.load(owner, key);
        }

        @Override public boolean save(TributeRoomBlob blob) {
            return TributeRoomStore.saveOnIo(blob);
        }
    };

    private TributeVisitWaitingRoom() {}

    /**
     * Write the room {@code player} has waiting in the record filed under {@code key}, if there is one.
     * Never throws: anything that goes wrong leaves the record where it is.
     *
     * @param fits whether a saved room is the size a room is stood at. One that is not counts as no room, as
     *             it did to the visit, which was stood from the default
     */
    static Outcome write(TributeVisitRecordStore records, UUID player, String key, Predicate<TributeRoomBlob> fits, Rooms rooms) {
        try {
            if (!records.has(player, key)) return Outcome.NONE;
            TributeVisitRecord record = records.read(player, key).orElse(null);
            // A whole visit's record is the login's to put back (TributeVisitRestore), never this.
            if (record == null || !record.roomOnly()) return Outcome.NONE;
            Optional<TributeRoomBlob> saved = rooms.load(player, TributeVisitRoom.key(record.room(), key)).filter(fits);
            Optional<TributeRoomBlob> room = TributeVisitRoom.restored(record.room(), saved, System.currentTimeMillis());
            if (room.isEmpty()) {
                if (TributeVisitRoom.landed(record.room(), saved)) {
                    records.delete(player, key);
                    return Outcome.LANDED;
                }
                records.setAside(player, key, "the room it builds on is gone");
                return Outcome.UNUSABLE;
            }
            if (!rooms.save(room.get())) return Outcome.FAILED;
            records.delete(player, key);
            return Outcome.WRITTEN;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute visit: could not write the room waiting under '{}'; its record is kept", key, e);
            return Outcome.FAILED;
        }
    }
}
