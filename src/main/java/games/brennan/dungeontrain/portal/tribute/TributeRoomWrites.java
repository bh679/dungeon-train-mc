package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.nio.file.Path;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiPredicate;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * The one way a player's room file is written, whoever changes it. A room from an earlier visit may still be
 * waiting to be saved ({@link TributeVisitWaitingRoom}); every write here puts that room on disk first, or does
 * not write. A write that went round this would leave the waiting room built on a file that has moved on.
 *
 * <p>{@code TributeRoomWritesScanTest} fails when anything else writes a room file. Everything here runs on the
 * room files' IO thread ({@link TributeRoomStore#supplyIo}) but for {@link #visitAsync}, which queues itself.</p>
 */
final class TributeRoomWrites {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long[] ONE_TRY = {};

    static final TributeRoomWrites LIVE = new TributeRoomWrites(TributeRoomStore::directory,
        TributeVisitRecordStore.DEFAULT, TributeRoomStore::write, TributeRoomStore.SAVE_RETRY_PAUSES_MS);

    private final Supplier<Path> rooms;
    private final TributeVisitRecordStore records;
    private final BiPredicate<Path, TributeRoomBlob> writer;
    private final long[] pauses;

    /**
     * @param writer {@link TributeRoomStore#write}, or a test's stand-in for a disk that fails
     * @param pauses the wait before each further try of a visit's save
     */
    TributeRoomWrites(Supplier<Path> rooms, TributeVisitRecordStore records, BiPredicate<Path, TributeRoomBlob> writer, long[] pauses) {
        this.rooms = rooms;
        this.records = records;
        this.writer = writer;
        this.pauses = pauses;
    }

    /**
     * Put the room {@code owner} has waiting under {@code key} on disk, tried once: whoever asks is waited for, and
     * asks again. While it is {@link TributeVisitWaitingRoom.Outcome#stillWaiting()} the file may not be written.
     */
    TributeVisitWaitingRoom.Outcome land(String owner, String key) {
        UUID player = uuidOf(owner);
        if (player == null) return TributeVisitWaitingRoom.Outcome.NONE;
        TributeVisitWaitingRoom.Outcome outcome = TributeVisitWaitingRoom.beforeWrite(records, player, key, disk);
        if (outcome != TributeVisitWaitingRoom.Outcome.NONE) {
            LOGGER.info("[DungeonTrain] tribute room: {}'s room under '{}' was waiting to be saved since an earlier visit: {}", player, key, outcome);
        }
        return outcome;
    }

    /**
     * The owner's build on the train: {@code change} folded onto the room as stored now. False, and nothing
     * written, when there is no room to add to, one still waits, or a newer save is queued: it is tried again.
     */
    boolean edit(String owner, String key, UnaryOperator<TributeRoomBlob> change) {
        if (!TributeRoomKeys.isKey(key)) return false;
        TributeVisitWaitingRoom.Outcome waiting = land(owner, key);
        if (waiting.stillWaiting()) return false;
        // This edit was made on the room as it stood before that visit. Where both changed one block the edit
        // is what stays, so the room as the visit left it is kept as well.
        if (waiting == TributeVisitWaitingRoom.Outcome.WRITTEN && !disk.keep(owner, key)) {
            LOGGER.warn("[DungeonTrain] tribute room: no copy kept of {}'s room as their visit left it", owner);
        }
        Path file = file(owner, key);
        TributeRoomBlob base = TributeRoomStore.loadToEdit(file).or(() -> TributeRoomStore.loadByOwner(file, legacy(owner), key)).orElse(null);
        if (base == null) {
            LOGGER.warn("[DungeonTrain] tribute room: {} built in their room on the train, but it has no save under '{}' to add to", owner, key);
            return false;
        }
        return TributeRoomStore.saveOver(file, base, change.apply(base), writer);
    }

    /**
     * {@code room} in place of the one saved now, which the caller has read and kept. False, and nothing written,
     * when a waiting room turned up since that read: it would not have been kept.
     */
    boolean replace(TributeRoomBlob room) {
        if (!TributeRoomKeys.isKey(room.difficulty())) return false;
        TributeVisitWaitingRoom.Outcome waiting = land(room.owner(), room.difficulty());
        if (waiting.stillWaiting() || waiting == TributeVisitWaitingRoom.Outcome.WRITTEN) return false;
        return TributeRoomStore.writeAndTell(file(room.owner(), room.difficulty()), room, writer);
    }

    /**
     * Queue the room a visit left, stood from {@code base}, and return at once. Reads see it from this moment on.
     * Completes on the IO thread with whether it landed.
     */
    CompletableFuture<Boolean> visitAsync(TributeRoomBlob base, TributeRoomBlob left) {
        String key = left.difficulty();
        if (!TributeRoomKeys.isKey(key)) {
            LOGGER.warn("[DungeonTrain] tribute room: {}'s room has no key to save under ('{}')", left.ownerName(), key);
            return CompletableFuture.completedFuture(false);
        }
        Path file = file(left.owner(), key);
        return TributeRoomStore.saveAsync(file, left, pauses, writer, () -> onWaiting(base, left));
    }

    /** {@code left} as it may be written: over a waiting room that landed only now, it is what the visit changed. Null: not at all. */
    @Nullable
    private TributeRoomBlob onWaiting(TributeRoomBlob base, TributeRoomBlob left) {
        TributeVisitWaitingRoom.Outcome waiting = land(left.owner(), left.difficulty());
        if (waiting.stillWaiting()) return null;
        if (waiting != TributeVisitWaitingRoom.Outcome.WRITTEN) return left;
        if (!disk.keep(left.owner(), left.difficulty())) return null;
        return TributeVisitRoom.restored(TributeVisitRoom.encode(base, left), onDisk(left.owner(), left.difficulty()),
            System.currentTimeMillis()).orElse(left);
    }

    /**
     * The room of a visit that was cut short, from its {@code record}, whatever world its player is in now. False
     * when it has to be tried again: it does not save, or the room it builds on is out of reach. When there is no
     * longer a room it can go on, it is kept aside and this is true: what the player carried must not wait for it.
     */
    boolean putBack(TributeVisitRecord record) {
        String owner = TributeRoomStore.dashless(record.player());
        // Under the room's own key: the record's is the player's at its last checkpoint, which a visit that
        // turned Free Play no longer shares with the room it loaded.
        String key = TributeVisitRoom.key(record.room(), record.key());
        if (!TributeRoomKeys.isKey(key) || land(owner, key).stillWaiting()) return false;
        Optional<TributeRoomBlob> there = onDisk(owner, key);
        Optional<TributeRoomBlob> saved = there.filter(b -> TributeVisitRoom.sameBox(record.room(), b));
        if (saved.isEmpty() && !TributeVisitRoom.isWhole(record.room())) {
            if (there.isEmpty() && !disk.lost(record.player(), key)) return false;
            return records.keepRoomAside(record, there.isEmpty() ? "the room it builds on is gone" : "the room saved now is another size");
        }
        TributeRoomBlob room = TributeVisitRoom.restored(record.room(), saved, System.currentTimeMillis()).orElse(null);
        if (room == null) return true;
        if (TributeVisitRoom.movedOn(record.room(), saved) && !disk.keep(owner, key)) return false;
        return TributeRoomStore.saveOnIo(file(owner, key), room, pauses, writer);
    }

    // ---- the files ---------------------------------------------------------------

    /**
     * What is on disk, past any save still queued: that one is written after this, and holds no waiting room.
     * The waiting room is the only thing written without asking for the waiting room first.
     */
    private final TributeVisitWaitingRoom.Rooms disk = new TributeVisitWaitingRoom.Rooms() {
        @Override public Optional<TributeRoomBlob> load(UUID owner, String key) {
            return onDisk(TributeRoomStore.dashless(owner), key);
        }

        @Override public boolean lost(UUID owner, String key) {
            String id = TributeRoomStore.dashless(owner);
            return TributeRoomStore.lost(file(id, key), legacy(id), key);
        }

        @Override public boolean save(TributeRoomBlob blob) {
            return TributeRoomStore.writeFirst(file(blob.owner(), blob.difficulty()), blob, ONE_TRY, writer, () -> false);
        }

        @Override public boolean keep(String owner, String key) {
            return TributeRoomStore.putAsideOnce(rooms.get(), owner, key, System.currentTimeMillis());
        }
    };

    private Optional<TributeRoomBlob> onDisk(String owner, String key) {
        return TributeRoomStore.readFile(file(owner, key))
            .or(() -> TributeRoomStore.readFile(legacy(owner)).filter(b -> key.equals(b.difficulty())));
    }

    private Path file(String owner, String key) {
        return rooms.get().resolve(owner + "." + key + ".nbt");
    }

    private Path legacy(String owner) {
        return rooms.get().resolve(owner + ".nbt");
    }

    /** Null for an owner that is no uuid: nobody by that name has visited anything. */
    @Nullable
    static UUID uuidOf(String dashless) {
        if (dashless.length() != 32) return null;
        try {
            return new UUID(Long.parseUnsignedLong(dashless, 0, 16, 16), Long.parseUnsignedLong(dashless, 16, 32, 16));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
