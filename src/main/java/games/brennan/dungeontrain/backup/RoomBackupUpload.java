package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.compat.photo.album.KeptPictures;
import games.brennan.dungeontrain.portal.tribute.TributeRoomBlob;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * The body of a tribute room's copy for the relay's {@code POST /backup/room} (dp-relay {@code room-backups.js}).
 *
 * <pre>
 * { "v": 1, "uuid", "name", "key", "place", "dedicated", "rev", "savedAt", "items", "blocks", "modVersion", "sha",
 *   "state": "ok"|"unreadable"|"too_large", "blob": "&lt;base64 of the room file, byte for byte&gt;",
 *   "pictures": {"&lt;hash&gt;": "&lt;base64 PNG&gt;"}, "picturesMissing": n, "bytes": n, "share": bool, "recap": base64 }
 * </pre>
 *
 * <p>The room file has every block and everything in its chests, but a photo only names its picture, so those
 * travel beside it while they fit. A room over the limit sends only its size, so somebody can see it has no
 * copy. A file that doesn't read is sent as it is: it may be all there is left of a room.</p>
 */
final class RoomBackupUpload {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int SCHEMA = 1;
    /** What the relay takes for the room file and its pictures together. */
    static final int MAX_BYTES = 8 * 1024 * 1024;
    /** The key of a room file from before rooms were keyed that doesn't say its difficulty. */
    static final String NO_KEY = "unfiled";

    private static final Set<String> AIR = Set.of("minecraft:air", "minecraft:cave_air", "minecraft:void_air");

    /** Who is sending, and from which game folder. {@code hosted}: this game is not their own (a server, a LAN host). */
    record Sender(String uuid, String name, boolean hosted, String place, String modVersion) {}

    /** One room file as read from disk. {@code key} null: from before rooms were keyed, so the room itself says. */
    record RoomFile(String fileName, @Nullable String key, byte[] bytes, String sha) {}

    private RoomBackupUpload() {}

    static String body(Sender who, RoomFile file, Function<String, Optional<byte[]>> png) {
        TributeRoomBlob room = read(file);
        String key = file.key() != null ? file.key() : room == null || room.difficulty().isEmpty() ? NO_KEY : room.difficulty();
        JsonObject o = new JsonObject();
        o.addProperty("v", SCHEMA);
        o.addProperty("uuid", who.uuid());
        if (!who.name().isEmpty()) o.addProperty("name", who.name());
        o.addProperty("key", key);
        o.addProperty("place", who.place());
        o.addProperty("dedicated", who.hosted());
        o.addProperty("modVersion", who.modVersion());
        o.addProperty("file", file.fileName());
        o.addProperty("sha", file.sha());
        if (room != null) {
            o.addProperty("rev", room.revision());
            o.addProperty("savedAt", room.savedAtMs());
            o.addProperty("items", items(room.snapshot()));
            o.addProperty("blocks", blocks(room.snapshot()));
        }
        RoomShare.add(o, room, who.hosted());
        o.addProperty("bytes", file.bytes().length);
        if (file.bytes().length > MAX_BYTES) {
            o.addProperty("state", "too_large");
            LOGGER.warn("[DungeonTrain] Tribute room {} is too large to back up to the relay: {} bytes, the limit is {}. It is safe on this computer.",
                file.fileName(), file.bytes().length, MAX_BYTES);
            return o.toString();
        }
        o.addProperty("state", room == null ? "unreadable" : "ok");
        o.addProperty("blob", Base64.getEncoder().encodeToString(file.bytes()));
        if (room != null) addPictures(o, file, KeptPictures.in(room.snapshot()), png);
        return o.toString();
    }

    private static void addPictures(JsonObject o, RoomFile file, KeptPictures.Found photos, Function<String, Optional<byte[]>> png) {
        JsonObject pictures = new JsonObject();
        int missing = photos.unknown();
        long room = MAX_BYTES - file.bytes().length;
        for (String hash : photos.hashes()) {
            byte[] bytes = png.apply(hash).orElse(null);
            if (bytes == null || bytes.length > room) {
                missing++;
                continue;
            }
            room -= bytes.length;
            pictures.addProperty(hash, Base64.getEncoder().encodeToString(bytes));
        }
        if (pictures.size() > 0) o.add("pictures", pictures);
        if (missing == 0) return;
        o.addProperty("picturesMissing", missing);
        LOGGER.warn("[DungeonTrain] Tribute room {}: {} photo(s) backed up without their picture", file.fileName(), missing);
    }

    @Nullable
    private static TributeRoomBlob read(RoomFile file) {
        try {
            TributeRoomBlob room = TributeRoomBlob.decode(
                NbtIo.readCompressed(new ByteArrayInputStream(file.bytes()), NbtAccounter.unlimitedHeap()));
            if (room == null) LOGGER.warn("[DungeonTrain] Tribute room {} holds no room; backed up as it is", file.fileName());
            return room;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Tribute room {} doesn't read, backed up as it is: {}", file.fileName(), e.toString());
            return null;
        }
    }

    /** How many blocks a room holds. Its cells list the air too, when it began as the template. */
    static long blocks(CompoundTag snapshot) {
        return snapshot.getList("cells", Tag.TAG_COMPOUND).stream()
            .filter(cell -> !AIR.contains(((CompoundTag) cell).getCompound("s").getString("Name"))).count();
    }

    /** How many items {@code tag} holds: every stack at any depth, so what is in a box in a chest counts, and the box. */
    static long items(Tag tag) {
        long total = 0;
        if (tag instanceof ListTag list) {
            for (Tag child : list) total += items(child);
        } else if (tag instanceof CompoundTag compound) {
            if (compound.contains("id", Tag.TAG_STRING) && compound.contains("count", Tag.TAG_ANY_NUMERIC)) {
                total += Math.max(0, compound.getInt("count"));
            }
            for (String key : compound.getAllKeys()) total += items(compound.get(key));
        }
        return total;
    }
}
