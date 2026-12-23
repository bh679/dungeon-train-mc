package games.brennan.dungeontrain.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/**
 * A player's Dungeon Chest and Tribute Chest, every profile and room of each, as a backup carries them
 * (dp-relay {@code player-chests.js}).
 *
 * <pre>
 * "chests": { "dungeon": { "&lt;profile&gt;": { "items": [Stack], "emeralds", "sets", "shown" } },
 *             "tribute": { "&lt;room key&gt;": [Stack] },
 *             "raw"?: "&lt;base64 gzip NBT: {dungeon, tribute}, the stored tags whole&gt;", "notes"?: ["&lt;code&gt;"] }
 * Stack = { "slot", "id", "count", "nbt", "life"? }, or { "slot", "id", "count", "tooBig": true }
 * </pre>
 *
 * <p>{@code slot} is the number the chest's own file uses. {@code notes} says what is missing and why. The block
 * goes in last and only into the room left over ({@link #attach}): however big a chest is, it never costs the
 * player the rest of the backup.</p>
 *
 * @param dungeon the Dungeon Chest store's tag, empty when there is none, null when its file does not read
 * @param tribute the Tribute Chest store's tag, likewise
 */
public record ChestsSnapshot(@Nullable CompoundTag dungeon, @Nullable CompoundTag tribute) {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String FIELD = "chests";
    static final String NOTE_TOO_LARGE = "too_large";
    static final String NOTE_RAW_TOO_LARGE = "raw_too_large";
    static final String NOTE_DUNGEON_UNREADABLE = "dungeon_unreadable";
    static final String NOTE_TRIBUTE_UNREADABLE = "tribute_unreadable";

    /** Nothing kept in either. */
    public static final ChestsSnapshot NONE = new ChestsSnapshot(new CompoundTag(), new CompoundTag());

    /**
     * Both chests as they stand, changes not on disk yet included. Taken here and not on the backup's own thread,
     * so they match the inventory beside them; a file that has not changed is not read again. Server thread.
     */
    public static ChestsSnapshot current(UUID player) {
        return new ChestsSnapshot(DungeonChestStore.DEFAULT.current(player), TributeChestStore.DEFAULT.current(player));
    }

    /** Both chests from their files, for when no world is open. Any thread. */
    public static ChestsSnapshot fromFiles(UUID player) {
        return new ChestsSnapshot(DungeonChestStore.DEFAULT.onDisk(player), TributeChestStore.DEFAULT.onDisk(player));
    }

    /**
     * {@code body} (its text is {@code text}) with the chests added where they fit in {@code maxBytes}: whole,
     * else without the raw copy, else only a note that they are missing. {@code text} back when there is nothing
     * to add, or no room even for that.
     */
    String attach(JsonObject body, String text, int maxBytes) {
        try {
            JsonObject listed = listed();
            if (listed == null) return text;
            byte[] raw = raw();
            if (raw != null && raw.length <= PlayerBackupSnapshot.MAX_BLOB_BYTES) {
                JsonObject whole = listed.deepCopy();
                whole.addProperty("raw", Base64.getEncoder().encodeToString(raw));
                String fits = with(body, whole, maxBytes);
                if (fits != null) return fits;
            }
            note(listed, NOTE_RAW_TOO_LARGE);
            String fits = with(body, listed, maxBytes);
            if (fits != null) return fits;
            LOGGER.warn("[DungeonTrain] Player backup: no room for the Dungeon and Tribute Chests; sent without them");
            JsonObject missing = new JsonObject();
            note(missing, NOTE_TOO_LARGE);
            fits = with(body, missing, maxBytes);
            return fits != null ? fits : text;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player backup: couldn't add the Dungeon and Tribute Chests: {}", e.toString());
            return text;
        }
    }

    /** The text of {@code body} holding {@code chests}, or null when it would be too long. */
    @Nullable
    private static String with(JsonObject body, JsonObject chests, int maxBytes) {
        JsonObject full = body.deepCopy();
        full.add(FIELD, chests);
        String text = full.toString();
        return text.getBytes(StandardCharsets.UTF_8).length <= maxBytes ? text : null;
    }

    /** Everything but the raw copy, or null when there is nothing to say. */
    @Nullable
    private JsonObject listed() {
        JsonObject out = new JsonObject();
        JsonObject dungeonChests = new JsonObject();
        if (dungeon == null) note(out, NOTE_DUNGEON_UNREADABLE);
        else for (String profile : dungeon.getAllKeys()) dungeonChests.add(profile, dungeonChest(dungeon.getCompound(profile)));
        JsonObject tributeChests = new JsonObject();
        if (tribute == null) note(out, NOTE_TRIBUTE_UNREADABLE);
        else for (String key : tribute.getAllKeys()) {
            JsonArray items = stacks(tribute.getCompound(key).getList(TributeChestStore.TAG_ITEMS, Tag.TAG_COMPOUND));
            if (!items.isEmpty()) tributeChests.add(key, items);
        }
        if (!out.has("notes") && dungeonChests.isEmpty() && tributeChests.isEmpty()) return null;
        out.add("dungeon", dungeonChests);
        out.add("tribute", tributeChests);
        return out;
    }

    private static JsonObject dungeonChest(CompoundTag chest) {
        JsonObject out = new JsonObject();
        out.add("items", stacks(chest.getList(DungeonChestStore.TAG_ITEMS, Tag.TAG_COMPOUND)));
        out.addProperty("emeralds", Math.max(0, chest.getLong(DungeonChestStore.TAG_EMERALDS)));
        out.addProperty("sets", Math.max(1, chest.getInt(DungeonChestStore.TAG_SETS)));
        out.addProperty("shown", Math.max(1, chest.getInt(DungeonChestStore.TAG_SHOWN)));
        return out;
    }

    private static JsonArray stacks(ListTag entries) {
        JsonArray out = new JsonArray();
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i).copy();
            int slot = entry.getInt(DungeonChestStore.TAG_SLOT);
            String life = entry.getString(DungeonChestStore.TAG_LIFE);
            entry.remove(DungeonChestStore.TAG_SLOT);
            entry.remove(DungeonChestStore.TAG_LIFE);
            JsonObject stack = PlayerBackupSnapshot.stackJson(slot, entry, null);
            if (stack == null) stack = tooBig(slot, entry);
            if (stack == null) continue;
            if (!life.isEmpty()) stack.addProperty("life", life);
            out.add(stack);
        }
        return out;
    }

    /** What is said of a stack too long to list: it is whole in the raw copy. Null when it has no id. */
    @Nullable
    private static JsonObject tooBig(int slot, CompoundTag entry) {
        if (entry.getString("id").isEmpty()) return null;
        JsonObject out = new JsonObject();
        out.addProperty("slot", slot);
        out.addProperty("id", entry.getString("id"));
        out.addProperty("count", Math.max(1, entry.getInt("count")));
        out.addProperty("tooBig", true);
        return out;
    }

    private static void note(JsonObject into, String code) {
        JsonArray notes = into.has("notes") ? into.getAsJsonArray("notes") : new JsonArray();
        notes.add(code);
        into.add("notes", notes);
    }

    private byte @Nullable [] raw() {
        CompoundTag root = new CompoundTag();
        if (dungeon != null) root.put("dungeon", dungeon);
        if (tribute != null) root.put("tribute", tribute);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            NbtIo.writeCompressed(root, out);
            return out.toByteArray();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Player backup: couldn't write the raw chests: {}", e.toString());
            return null;
        }
    }
}
