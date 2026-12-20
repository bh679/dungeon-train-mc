package games.brennan.dungeontrain.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.block.dungeonchest.DungeonChestSlots;
import games.brennan.dungeontrain.player.DungeonChestStore;
import games.brennan.dungeontrain.tribute.TributeChestStore;
import net.minecraft.SharedConstants;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.TagParser;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Both chests go up whole, and never cost the player the rest of their backup. */
final class ChestsSnapshotTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String LIFE = "a".repeat(32);
    private static final int LIMIT = PlayerBackupSnapshot.MAX_BODY_CHARS;
    private static HolderLookup.Provider registries;

    @TempDir
    Path dir;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        registries = RegistryAccess.fromRegistryOfRegistries(BuiltInRegistries.REGISTRY);
    }

    private static DungeonChestStore.Chest chest(ItemStack first, long emeralds) {
        List<ItemStack> items = new ArrayList<>(Collections.nCopies(DungeonChestSlots.SIZE, ItemStack.EMPTY));
        items.set(0, first);
        items.set(DungeonChestSlots.SIZE - 1, new ItemStack(Items.IRON_HOE));
        List<String> lives = new ArrayList<>(Collections.nCopies(DungeonChestSlots.SIZE, ""));
        lives.set(0, LIFE);
        return new DungeonChestStore.Chest(items, lives, emeralds, 2, 3, List.of());
    }

    private static ListTag tributeItems(int slot, String id, int count, String pad) {
        CompoundTag entry = new CompoundTag();
        entry.putInt("Slot", slot);
        entry.putString("id", id);
        entry.putInt("count", count);
        if (!pad.isEmpty()) {
            entry.putString("pad", pad); // twice, as one saved string can hold 64 KB at most
            entry.putString("pad2", pad);
        }
        ListTag out = new ListTag();
        out.add(entry);
        return out;
    }

    private static JsonObject body() {
        JsonObject body = new JsonObject();
        body.addProperty("items", "the items");
        body.addProperty("blob", "the playerdata");
        return body;
    }

    private static JsonObject attach(ChestsSnapshot chests, JsonObject body, int limit) {
        return JsonParser.parseString(chests.attach(body, body.toString(), limit)).getAsJsonObject();
    }

    private static CompoundTag raw(JsonObject chests) throws Exception {
        return NbtIo.readCompressed(new ByteArrayInputStream(Base64.getDecoder().decode(chests.get("raw").getAsString())),
            NbtAccounter.unlimitedHeap());
    }

    @Test
    @DisplayName("every profile and room of both chests comes back exactly: items, lives, emeralds and sets")
    void roundTrip() throws Exception {
        DungeonChestStore dungeon = new DungeonChestStore(dir.resolve("d"));
        dungeon.save(PLAYER, "hard", chest(new ItemStack(Items.NETHERITE_HELMET), 5_000_000_000L), registries);
        dungeon.save(PLAYER, "hard_freeplay", chest(new ItemStack(Items.LEATHER_HELMET), 0), registries);
        TributeChestStore tribute = new TributeChestStore(dir.resolve("t"));
        tribute.setItems(PLAYER, "hard", tributeItems(26, "minecraft:golden_apple", 16, ""));
        tribute.setItems(PLAYER, "freeplay", tributeItems(0, "minecraft:dirt", 1, ""));

        ChestsSnapshot taken = new ChestsSnapshot(dungeon.current(PLAYER), tribute.onDisk(PLAYER));
        JsonObject sent = attach(taken, body(), LIMIT).getAsJsonObject("chests");

        assertEquals(java.util.Set.of("hard", "hard_freeplay"), sent.getAsJsonObject("dungeon").keySet());
        JsonObject hard = sent.getAsJsonObject("dungeon").getAsJsonObject("hard");
        assertEquals(5_000_000_000L, hard.get("emeralds").getAsLong());
        assertEquals(2, hard.get("sets").getAsInt());
        assertEquals(3, hard.get("shown").getAsInt());
        JsonArray items = hard.getAsJsonArray("items");
        assertEquals(2, items.size());
        JsonObject helmet = items.get(0).getAsJsonObject();
        assertEquals(LIFE, helmet.get("life").getAsString());
        ItemStack back = ItemStack.parseOptional(registries, TagParser.parseTag(helmet.get("nbt").getAsString()));
        assertTrue(ItemStack.matches(new ItemStack(Items.NETHERITE_HELMET), back));
        assertEquals(DungeonChestSlots.SIZE, items.get(1).getAsJsonObject().get("slot").getAsInt(), "the file's own number");
        assertFalse(items.get(1).getAsJsonObject().has("life"));
        JsonObject apple = sent.getAsJsonObject("tribute").getAsJsonArray("hard").get(0).getAsJsonObject();
        assertEquals(26, apple.get("slot").getAsInt());
        assertEquals(16, apple.get("count").getAsInt());
        assertEquals(1, sent.getAsJsonObject("tribute").getAsJsonArray("freeplay").size());
        assertFalse(sent.has("notes"));

        CompoundTag raw = raw(sent);
        assertEquals(NbtIo.readCompressed(dungeon.file(PLAYER), NbtAccounter.unlimitedHeap()), raw.getCompound("dungeon"));
        assertEquals(tribute.onDisk(PLAYER), raw.getCompound("tribute"));
    }

    @Test
    @DisplayName("a chest not written to disk yet is the one that goes up, and taking the copy writes nothing")
    void stagedWins() {
        DungeonChestStore store = new DungeonChestStore(dir);
        store.save(PLAYER, "hard", chest(new ItemStack(Items.IRON_HELMET), 1), registries);
        store.save(PLAYER, "easy", chest(new ItemStack(Items.IRON_HELMET), 2), registries);
        store.stage(PLAYER, "hard", chest(new ItemStack(Items.DIAMOND_HELMET), 9), registries);
        CompoundTag now = store.current(PLAYER);
        assertEquals(9, now.getCompound("hard").getLong("Emeralds"));
        assertEquals(2, now.getCompound("easy").getLong("Emeralds"));
        assertEquals(1, store.onDisk(PLAYER).getCompound("hard").getLong("Emeralds"));
        assertTrue(store.hasStaged(PLAYER));
    }

    @Test
    @DisplayName("with neither chest the upload is what it always was")
    void nothingKept() {
        JsonObject body = body();
        assertEquals(body.toString(), ChestsSnapshot.NONE.attach(body, body.toString(), LIMIT));
    }

    @Test
    @DisplayName("a damaged file is noted, left where it is, and the other chest still goes up")
    void damagedFile() throws Exception {
        TributeChestStore tribute = new TributeChestStore(dir);
        Path file = dir.resolve(PLAYER + ".dat");
        Files.writeString(file, "not a chest");
        assertNull(tribute.onDisk(PLAYER));
        assertNull(new DungeonChestStore(dir).current(PLAYER));
        assertEquals("not a chest", Files.readString(file));
        CompoundTag dungeon = new CompoundTag();
        dungeon.put("hard", new CompoundTag());
        JsonObject sent = attach(new ChestsSnapshot(dungeon, null), body(), LIMIT);
        assertEquals("the items", sent.get("items").getAsString());
        assertEquals("[\"tribute_unreadable\"]", sent.getAsJsonObject("chests").get("notes").toString());
        assertTrue(sent.getAsJsonObject("chests").getAsJsonObject("dungeon").has("hard"));
    }

    @Test
    @DisplayName("a stack too long to list keeps its place in the list and is whole in the raw copy")
    void oversizedStack() throws Exception {
        TributeChestStore tribute = new TributeChestStore(dir);
        tribute.setItems(PLAYER, "hard", tributeItems(4, "minecraft:shulker_box", 1, "x".repeat(PlayerBackupSnapshot.MAX_NBT / 2)));
        JsonObject sent = attach(new ChestsSnapshot(new CompoundTag(), tribute.onDisk(PLAYER)), body(), LIMIT).getAsJsonObject("chests");
        JsonObject box = sent.getAsJsonObject("tribute").getAsJsonArray("hard").get(0).getAsJsonObject();
        assertTrue(box.get("tooBig").getAsBoolean());
        assertEquals(4, box.get("slot").getAsInt());
        assertFalse(box.has("nbt"));
        assertEquals(tribute.onDisk(PLAYER), raw(sent).getCompound("tribute"));
    }

    @Test
    @DisplayName("no room: the raw copy goes first, then the chests, and the rest of the backup never")
    void noRoom() {
        CompoundTag kept = new CompoundTag();
        CompoundTag hard = new CompoundTag();
        hard.put("Items", tributeItems(0, "minecraft:book", 1, "é剑".repeat(500)));
        kept.put("hard", hard);
        ChestsSnapshot chests = new ChestsSnapshot(new CompoundTag(), kept);
        JsonObject whole = attach(chests, body(), LIMIT);
        assertTrue(whole.getAsJsonObject("chests").has("raw"));

        int bytes = whole.toString().getBytes(StandardCharsets.UTF_8).length;
        JsonObject listed = attach(chests, body(), bytes - 1);
        assertFalse(listed.getAsJsonObject("chests").has("raw"));
        assertEquals("[\"raw_too_large\"]", listed.getAsJsonObject("chests").get("notes").toString());
        assertEquals(1, listed.getAsJsonObject("chests").getAsJsonObject("tribute").size());

        JsonObject noted = attach(chests, body(), 200);
        assertEquals("{\"notes\":[\"too_large\"]}", noted.get("chests").toString());
        assertEquals("the playerdata", noted.get("blob").getAsString());
        assertEquals(body(), attach(chests, body(), 10), "no room even for the note");
    }

    @Test
    @DisplayName("what a change backup is called")
    void trigger() {
        assertEquals("echest_change", PlayerBackupEvents.trigger(true, true));
        assertEquals("chest_change", PlayerBackupEvents.trigger(false, true));
        assertEquals("progress_change", PlayerBackupEvents.trigger(false, false));
    }
}
