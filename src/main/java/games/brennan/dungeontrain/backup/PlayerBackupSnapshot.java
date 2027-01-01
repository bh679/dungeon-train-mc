package games.brennan.dungeontrain.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.PlayerEnderChestContainer;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One backup of a player's Ender Chest and playerdata, as the relay's {@code POST /backup/player}
 * takes it (dp-relay {@code player-backups.js}).
 *
 * <pre>
 * { "v": 1, "uuid": "&lt;no-dash&gt;", "name", "trigger": "logout"|"server_stop"|..., "world", "difficulty",
 *   "freePlay", "dedicated", "modVersion", "liveSlot",
 *   "vault"?: {@link games.brennan.dungeontrain.vault.VaultWatch#fieldFor},
 *   "takenAt": &lt;epoch ms, this computer's clock&gt;,
 *   "progress"?: {@link PlayerProgressSnapshot},
 *   "chests"?: {@link ChestsSnapshot},
 *   "items": { "schemaVersion": "1.0", "player": {uuid, name}, "inventory": [Stack], "armor": [Stack],
 *              "offhand": [Stack], "xpLevels": 27, "enderChests": { "&lt;ECP slot key&gt;": [Stack] } },
 *   "blob": "&lt;base64 gzip NBT: {playerdata, ecpStore?}&gt;" }
 * Stack = { "slot", "id", "count", "nbt": "&lt;SNBT&gt;", "summary"? }
 * </pre>
 *
 * <p>{@code items} is already the restore-snapshot layout DT's {@code scripts/restore/decode-player-items.py}
 * writes (armour slots 100..103, offhand -106), so the relay can list and restore it without parsing NBT.
 * {@code enderChests} holds every slot of ECP's store file, with the live chest taking its own slot.
 * {@code blob} is everything else, download-only: the full {@code saveWithoutId} tag and ECP's file.</p>
 *
 * <p>Limits mirror the relay's: a stack whose SNBT is over {@value #MAX_NBT} chars is left out of the
 * item view (it is still in the blob), and if the body would pass {@value #MAX_BODY_CHARS} the blob is
 * dropped first, then {@code progress}, and then nothing is sent, so an upload is never refused whole for one huge item.
 * {@code chests} goes in last, into the room that is left.</p>
 */
public final class PlayerBackupSnapshot {

    private static final Logger LOGGER = LogUtils.getLogger();

    public static final int SCHEMA = 1;
    static final int MAX_NBT = 64 * 1024;
    static final int MAX_BODY_CHARS = 1400 * 1024;
    static final int MAX_BLOB_BYTES = 1024 * 1024;
    static final int OFFHAND_SLOT = -106;
    static final int ARMOR_BASE = 100;
    static final int MAX_XP = 10_000;
    private static final Pattern SLOT_KEY = Pattern.compile("[a-z0-9_.:|-]{1,48}");

    /** What the backup is about, beyond the player's own data. */
    public record Meta(String trigger, String world, String difficulty, boolean freePlay, boolean dedicated,
                       String modVersion, String liveSlot, @javax.annotation.Nullable JsonObject vault) {

        /** A backup that belongs to no vault. */
        public Meta(String trigger, String world, String difficulty, boolean freePlay, boolean dedicated,
                    String modVersion, String liveSlot) {
            this(trigger, world, difficulty, freePlay, dedicated, modVersion, liveSlot, null);
        }
    }

    private PlayerBackupSnapshot() {}

    /**
     * Everything taken from the live player, on the server thread: copies only, so the rest can run
     * off-thread after the player object is gone.
     */
    public record Captured(UUID uuid, String name, Meta meta, JsonObject items, ListTag liveChest,
                           CompoundTag playerdata, Map<String, Map<String, Integer>> perks,
                           long takenAt, ChestsSnapshot chests) {}

    /** A capture for a player in no world: no inventory, XP or playerdata, only what the files hold. */
    static Captured withoutWorld(UUID uuid, String name, Meta meta, Map<String, Map<String, Integer>> perks,
                                 ChestsSnapshot chests) {
        JsonObject items = new JsonObject();
        items.addProperty("schemaVersion", "1.0");
        JsonObject player = new JsonObject();
        player.addProperty("uuid", noDashes(uuid));
        if (name != null) player.addProperty("name", name);
        items.add("player", player);
        for (String group : new String[] {"inventory", "armor", "offhand"}) items.add(group, new JsonArray());
        return new Captured(uuid, name, meta, items, null, null, perks, System.currentTimeMillis(), chests);
    }

    /** Copy what the backup needs out of the live player. Server thread; no I/O. */
    public static Captured capture(UUID uuid, String name, Meta meta, HolderLookup.Provider registries,
                                   Inventory inv, int xpLevels, PlayerEnderChestContainer liveChest,
                                   CompoundTag playerdata, Map<String, Map<String, Integer>> perks,
                                   ChestsSnapshot chests) {
        JsonObject items = new JsonObject();
        items.addProperty("schemaVersion", "1.0");
        JsonObject player = new JsonObject();
        player.addProperty("uuid", noDashes(uuid));
        if (name != null) player.addProperty("name", name);
        items.add("player", player);

        JsonArray inventory = new JsonArray();
        for (int i = 0; i < inv.items.size(); i++) addStack(inventory, i, inv.items.get(i), registries);
        JsonArray armor = new JsonArray();
        for (int i = 0; i < inv.armor.size(); i++) addStack(armor, ARMOR_BASE + i, inv.armor.get(i), registries);
        JsonArray offhand = new JsonArray();
        if (!inv.offhand.isEmpty()) addStack(offhand, OFFHAND_SLOT, inv.offhand.get(0), registries);
        items.add("inventory", inventory);
        items.add("armor", armor);
        items.add("offhand", offhand);
        items.addProperty("xpLevels", Math.max(0, Math.min(MAX_XP, xpLevels)));
        ListTag live = liveChest != null ? liveChest.createTag(registries) : null;
        return new Captured(uuid, name, meta, items, live, playerdata, perks,
            System.currentTimeMillis(), chests);
    }

    /**
     * The upload body, or null when it cannot fit. {@code ecpStore} is ECP's file for the player, or
     * null; the live chest replaces its own slot in it. {@code advancements} is every profile's
     * ({@code ProgressBackup.read}), or null when they couldn't be read; then no progress is sent at all,
     * so half a copy is never taken for the whole. Any thread.
     */
    public static String finish(Captured c, CompoundTag ecpStore,
                                Map<String, PlayerProgressSnapshot.Advancements> advancements) {
        Meta meta = c.meta();
        JsonObject items = c.items().deepCopy();
        Map<String, ListTag> slots = chestSlots(ecpStore);
        if (meta.liveSlot() != null && c.liveChest() != null) slots.put(meta.liveSlot(), c.liveChest());
        JsonObject chests = new JsonObject();
        for (Map.Entry<String, ListTag> e : slots.entrySet()) {
            if (!SLOT_KEY.matcher(e.getKey()).matches()) continue;
            chests.add(e.getKey(), stacksFromSavedList(e.getValue()));
        }
        items.add("enderChests", chests);

        JsonObject body = new JsonObject();
        body.addProperty("v", SCHEMA);
        body.addProperty("uuid", noDashes(c.uuid()));
        if (c.name() != null) body.addProperty("name", c.name());
        body.addProperty("trigger", meta.trigger());
        if (meta.world() != null) body.addProperty("world", meta.world());
        if (meta.difficulty() != null) body.addProperty("difficulty", meta.difficulty());
        body.addProperty("freePlay", meta.freePlay());
        body.addProperty("dedicated", meta.dedicated());
        if (meta.modVersion() != null) body.addProperty("modVersion", meta.modVersion());
        if (meta.liveSlot() != null && SLOT_KEY.matcher(meta.liveSlot()).matches()) {
            body.addProperty("liveSlot", meta.liveSlot());
        }
        body.addProperty("takenAt", c.takenAt());
        // Which vault this copy is of, and on which computer (dp-relay player-vault.js); never for Free Play.
        if (meta.vault() != null && !meta.freePlay()) body.add("vault", meta.vault());
        body.add("items", items);
        JsonObject progress = advancements == null ? null
            : new PlayerProgressSnapshot(advancements, c.perks()).toUpload();
        if (progress != null) body.add("progress", progress);
        String text = withBlob(body, blob(c.playerdata(), ecpStore));
        return text == null ? null : c.chests().attach(body, text, MAX_BODY_CHARS);
    }

    /** Attach {@code blob} if the body still fits; drop it, then the progress, if not; null when even the items don't fit. */
    static String withBlob(JsonObject body, byte[] blob) {
        if (blob != null && blob.length <= MAX_BLOB_BYTES) {
            body.addProperty("blob", Base64.getEncoder().encodeToString(blob));
            String s = body.toString();
            if (s.length() <= MAX_BODY_CHARS) return s;
            body.remove("blob");
            LOGGER.warn("[DungeonTrain] Player backup: raw data too large ({} bytes), sending the item view only",
                blob.length);
        }
        String s = body.toString();
        if (s.length() <= MAX_BODY_CHARS) return s;
        if (body.remove("progress") != null) {
            LOGGER.warn("[DungeonTrain] Player backup: {} chars with progress, sending the items without it", s.length());
            s = body.toString();
            if (s.length() <= MAX_BODY_CHARS) return s;
        }
        LOGGER.warn("[DungeonTrain] Player backup: item view alone is {} chars, over the relay's limit; skipped",
            s.length());
        return null;
    }

    /** ECP's store root: one list per slot key; anything else in it (backpack contents) is skipped. */
    static Map<String, ListTag> chestSlots(CompoundTag ecpStore) {
        Map<String, ListTag> out = new LinkedHashMap<>();
        if (ecpStore == null) return out;
        for (String key : ecpStore.getAllKeys()) {
            if (ecpStore.contains(key, Tag.TAG_LIST)) out.put(key, ecpStore.getList(key, Tag.TAG_COMPOUND));
        }
        return out;
    }

    /** A {@code SimpleContainer#createTag} list (each entry an item tag with a {@code Slot} byte). */
    public static JsonArray stacksFromSavedList(ListTag list) {
        JsonArray out = new JsonArray();
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i).copy();
            int slot = entry.getByte("Slot") & 0xFF;
            entry.remove("Slot");
            JsonObject s = stackJson(slot, entry, null);
            if (s != null) out.add(s);
        }
        return out;
    }

    private static void addStack(JsonArray into, int slot, ItemStack stack, HolderLookup.Provider registries) {
        if (stack.isEmpty()) return;
        Tag saved;
        try {
            saved = stack.save(registries);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player backup: couldn't save the stack in slot {}: {}", slot, e.toString());
            return;
        }
        if (!(saved instanceof CompoundTag tag)) return;
        String summary = stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME)
            ? stack.getHoverName().getString() : null;
        JsonObject s = stackJson(slot, tag, summary);
        if (s != null) into.add(s);
    }

    /** One stack's JSON, or null when it has no id or its SNBT is past the relay's per-stack limit. */
    static JsonObject stackJson(int slot, CompoundTag tag, String summary) {
        String id = tag.getString("id");
        if (id.isEmpty()) return null;
        String nbt = tag.toString();
        if (nbt.length() > MAX_NBT) {
            LOGGER.info("[DungeonTrain] Player backup: {} in slot {} is {} chars of NBT; kept in the raw data only",
                id, slot, nbt.length());
            return null;
        }
        JsonObject s = new JsonObject();
        s.addProperty("slot", slot);
        s.addProperty("id", id);
        s.addProperty("count", Math.max(1, tag.contains("count") ? tag.getInt("count") : 1));
        s.addProperty("nbt", nbt);
        if (summary != null && !summary.isBlank()) s.addProperty("summary", summary.length() > 200 ? summary.substring(0, 200) : summary);
        return s;
    }

    /** gzip NBT of {@code {playerdata, ecpStore?}}, or null if it can't be written. */
    static byte[] blob(CompoundTag playerdata, CompoundTag ecpStore) {
        CompoundTag root = new CompoundTag();
        root.putInt("v", SCHEMA);
        if (playerdata != null) root.put("playerdata", playerdata);
        if (ecpStore != null) root.put("ecpStore", ecpStore);
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            NbtIo.writeCompressed(root, out);
            return out.toByteArray();
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player backup: couldn't write the raw data: {}", e.toString());
            return null;
        }
    }

    static String noDashes(UUID uuid) {
        return uuid.toString().replace("-", "");
    }
}
