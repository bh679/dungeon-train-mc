package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.photo.album.KeptPictures;
import games.brennan.dungeontrain.net.relay.RoomRestoreClient;
import net.minecraft.core.Vec3i;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Puts a tribute room the relay kept a copy of ({@code backup.RoomBackups}) back as its owner's room, after an
 * admin chose to ({@code net.relay.RoomRestoreClient}). {@link TributeRestoreEvents} says when.
 *
 * <p>The room it replaces is kept beside it ({@link TributeRoomStore#putAside}), and what its owner already has is
 * left out ({@link TributeRestoreItems}). An <em>edit</em> is another thing: the player's own room with something in it
 * changed by an admin. It replaces only the very save it was made from, and nothing is left out. A last-death recap newer than the copy's stays with the room.
 * Everything here runs on the room files' IO thread and touches no level.</p>
 */
final class TributeRoomRestore {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Far over any room the relay takes, and far under what would trouble a server. */
    private static final long MAX_UNPACKED = 512L * 1024 * 1024;

    /** Why a restore was refused; {@link #code()} is what the relay records. */
    enum Refusal {
        SHA_MISMATCH, BAD_FILE, WRONG_PLAYER, WRONG_KEY, WRONG_SIZE, PICTURES_FAILED, NOT_KEPT, WRITE_FAILED,
        /** An edit of a save that is not the one here: they changed the room since. */
        CHANGED;

        String code() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /** The files as the relay sent them, and the SHA-256 it signed for each. */
    record Files(byte[] room, String sha256, Map<String, byte[]> pictures, Map<String, String> pictureShas) {}

    /** The room, or why not. */
    record Checked(@Nullable TributeRoomBlob room, @Nullable Refusal refusal) {}

    /** The room files and pictures of this game folder; a test keeps its own. */
    interface Disk {
        /** Put a room of theirs that is still waiting to be saved on disk. False while it does not save. */
        boolean ready(String owner, String key);

        @Nullable TributeRoomBlob load(String owner, String key);

        boolean putAside(String owner, String key, long nowMs);

        boolean save(TributeRoomBlob room);

        boolean keepPicture(String hash, byte[] png);

        Disk LIVE = new Disk() {
            @Override
            public boolean ready(String owner, String key) {
                return !TributeRoomWrites.LIVE.land(owner, key).stillWaiting();
            }

            @Override
            public TributeRoomBlob load(String owner, String key) {
                return TributeRoomStore.loadByOwner(owner, key).orElse(null);
            }

            @Override
            public boolean putAside(String owner, String key, long nowMs) {
                return TributeRoomStore.putAside(TributeRoomStore.directory(), owner, key, nowMs);
            }

            @Override
            public boolean save(TributeRoomBlob room) {
                return TributeRoomWrites.LIVE.replace(room);
            }

            @Override
            public boolean keepPicture(String hash, byte[] png) {
                return KeptPictures.keep(hash, png);
            }
        };
    }

    /** Why it was refused, or null with how many items were left out. */
    record Outcome(@Nullable Refusal refusal, int leftOut) {}

    private TributeRoomRestore() {}

    /** The room in {@code files}, when it is the signed one, and {@code owner}'s own under {@code key}. Writes nothing. */
    static Checked check(Files files, UUID owner, String key, Vec3i size) {
        if (!sha256(files.room()).equalsIgnoreCase(files.sha256())) return new Checked(null, Refusal.SHA_MISMATCH);
        boolean pictures = files.pictureShas().entrySet().stream().allMatch(e -> files.pictures().containsKey(e.getKey())
            && sha256(files.pictures().get(e.getKey())).equalsIgnoreCase(e.getValue()));
        if (!pictures) return new Checked(null, Refusal.SHA_MISMATCH);
        TributeRoomBlob room = read(files.room());
        if (room == null) return new Checked(null, Refusal.BAD_FILE);
        if (!room.owner().equals(TributeRoomStore.dashless(owner))) return new Checked(null, Refusal.WRONG_PLAYER);
        // A room from before rooms were filed by difficulty may say none; the relay's copy was filed by it.
        if (!TributeRoomKeys.isKey(key) || !(room.difficulty().isEmpty() || room.difficulty().equals(key))) {
            return new Checked(null, Refusal.WRONG_KEY);
        }
        return room.matches(size) ? new Checked(room, null) : new Checked(null, Refusal.WRONG_SIZE);
    }

    /**
     * Put {@code room} in place of the one saved now. Nothing is changed unless the one there is kept first.
     *
     * @param base     the save {@code room} is an edit of, or null for a lost room
     * @param holdings everything {@code owner} has, as saved tags: what of it is in a lost room is left out
     */
    static Outcome apply(Disk disk, Files files, TributeRoomBlob room, String key, @Nullable RoomRestoreClient.Base base,
                         List<? extends Tag> holdings, long nowMs) {
        if (!disk.ready(room.owner(), key)) return new Outcome(Refusal.WRITE_FAILED, 0);
        TributeRoomBlob there = disk.load(room.owner(), key);
        if (base != null && !isSave(there, base)) return new Outcome(Refusal.CHANGED, 0);
        for (String hash : files.pictureShas().keySet()) {
            if (!disk.keepPicture(hash, files.pictures().get(hash))) return new Outcome(Refusal.PICTURES_FAILED, 0);
        }
        TributeRestoreItems.Result items = base != null ? new TributeRestoreItems.Result(room.snapshot(), 0)
            : TributeRestoreItems.leaveOut(room.snapshot(), holdings);
        if (!disk.putAside(room.owner(), key, nowMs)) return new Outcome(Refusal.NOT_KEPT, 0);
        if (!disk.save(restored(room, there, items.snapshot(), key, nowMs))) return new Outcome(Refusal.WRITE_FAILED, 0);
        return new Outcome(null, items.leftOut());
    }

    /** Whether {@code there} is the save {@code base} names. */
    private static boolean isSave(@Nullable TributeRoomBlob there, RoomRestoreClient.Base base) {
        return there != null && there.revision() == base.revision() && there.savedAtMs() == base.savedAtMs();
    }

    /** {@code room} as a save newer than {@code there}, carrying the later of their two last-death recaps. Pure. */
    static TributeRoomBlob restored(TributeRoomBlob room, @Nullable TributeRoomBlob there, CompoundTag snapshot, String key, long nowMs) {
        TributeRoomBlob recap = there != null && there.hasReport() && (!room.hasReport() || there.reportAtMs() >= room.reportAtMs()) ? there : room;
        int revision = Math.max(room.revision(), there == null ? 0 : there.revision()) + 1;
        return new TributeRoomBlob(room.owner(), room.ownerName(), snapshot, revision, nowMs, key,
            recap.report(), recap.reportMessage(), recap.reportAtMs());
    }

    @Nullable
    private static TributeRoomBlob read(byte[] file) {
        try {
            return TributeRoomBlob.decode(NbtIo.readCompressed(new ByteArrayInputStream(file), NbtAccounter.create(MAX_UNPACKED)));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] tribute room to put back doesn't read: {}", e.toString());
            return null;
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
