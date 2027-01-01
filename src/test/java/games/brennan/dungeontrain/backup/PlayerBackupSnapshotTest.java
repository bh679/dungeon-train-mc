package games.brennan.dungeontrain.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pins the {@code /backup/player} body the relay's player-backups.js validates. */
final class PlayerBackupSnapshotTest {

    private static final UUID ID = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");

    private static CompoundTag item(int slot, String id, int count) {
        CompoundTag t = new CompoundTag();
        t.putByte("Slot", (byte) slot);
        t.putString("id", id);
        t.putInt("count", count);
        return t;
    }

    private static ListTag list(CompoundTag... items) {
        ListTag l = new ListTag();
        for (CompoundTag t : items) l.add(t);
        return l;
    }

    private static PlayerBackupSnapshot.Captured captured(String liveSlot, ListTag live) {
        JsonObject items = new JsonObject();
        items.addProperty("schemaVersion", "1.0");
        items.add("inventory", new JsonArray());
        items.add("armor", new JsonArray());
        items.add("offhand", new JsonArray());
        items.addProperty("xpLevels", 5);
        PlayerBackupSnapshot.Meta meta = new PlayerBackupSnapshot.Meta("logout", "New World", "hard", false, false,
            "0.2191.0", liveSlot);
        CompoundTag pd = new CompoundTag();
        pd.putString("probe", "playerdata");
        return new PlayerBackupSnapshot.Captured(ID, "AshSeven", meta, items, live, pd,
            java.util.Map.of("normal", java.util.Map.of("health", 2)), 1_796_969_008_725L, ChestsSnapshot.NONE);
    }

    @Test
    @DisplayName("saved chest entries become restore stacks: Slot read as unsigned, then removed from the SNBT")
    void stacksFromSavedList() {
        JsonArray a = PlayerBackupSnapshot.stacksFromSavedList(list(item(80, "minecraft:elytra", 1), item(3, "minecraft:bread", 12)));
        assertEquals(2, a.size());
        JsonObject first = a.get(0).getAsJsonObject();
        assertEquals(80, first.get("slot").getAsInt());
        assertEquals("minecraft:elytra", first.get("id").getAsString());
        assertFalse(first.get("nbt").getAsString().contains("Slot"));
        assertEquals(12, a.get(1).getAsJsonObject().get("count").getAsInt());
    }

    @Test
    @DisplayName("a stack over the relay's SNBT limit is left out of the item view")
    void oversizeStackSkipped() {
        CompoundTag big = item(0, "minecraft:written_book", 1);
        big.put("pad", StringTag.valueOf("x".repeat(PlayerBackupSnapshot.MAX_NBT)));
        assertNull(PlayerBackupSnapshot.stackJson(0, big, null));
        assertNull(PlayerBackupSnapshot.stackJson(0, new CompoundTag(), null));
    }

    @Test
    @DisplayName("finish lists every ECP slot, lets the live chest win its own slot, and skips backpack data")
    void finishMergesSlots() {
        CompoundTag ecp = new CompoundTag();
        ecp.put("survival", list(item(0, "minecraft:dirt", 1)));
        ecp.put("survival|hard", list(item(0, "minecraft:stone", 1)));
        ecp.put("backpacks", new CompoundTag());
        String body = PlayerBackupSnapshot.finish(captured("survival|hard", list(item(5, "minecraft:diamond", 3))), ecp, java.util.Map.of());
        assertNotNull(body);
        JsonObject o = JsonParser.parseString(body).getAsJsonObject();
        assertEquals(1, o.get("v").getAsInt());
        assertEquals("7b7774bd61fc44b59b8b3f38ce70a443", o.get("uuid").getAsString());
        assertEquals("survival|hard", o.get("liveSlot").getAsString());
        assertEquals(1_796_969_008_725L, o.get("takenAt").getAsLong());
        JsonObject chests = o.getAsJsonObject("items").getAsJsonObject("enderChests");
        assertEquals(2, chests.size());
        assertEquals("minecraft:diamond", chests.getAsJsonArray("survival|hard").get(0).getAsJsonObject().get("id").getAsString());
        assertEquals("minecraft:dirt", chests.getAsJsonArray("survival").get(0).getAsJsonObject().get("id").getAsString());
        assertTrue(o.has("blob"));
    }

    @Test
    @DisplayName("the blob is gzip NBT holding the playerdata and ECP's file")
    void blobRoundTrips() throws Exception {
        CompoundTag ecp = new CompoundTag();
        ecp.put("survival", list(item(0, "minecraft:dirt", 1)));
        String body = PlayerBackupSnapshot.finish(captured("survival", null), ecp, null);
        byte[] blob = Base64.getDecoder().decode(JsonParser.parseString(body).getAsJsonObject().get("blob").getAsString());
        CompoundTag root = NbtIo.readCompressed(new ByteArrayInputStream(blob), NbtAccounter.unlimitedHeap());
        assertEquals("playerdata", root.getCompound("playerdata").getString("probe"));
        assertTrue(root.getCompound("ecpStore").contains("survival"));
    }

    @Test
    @DisplayName("too big: the blob goes first; the item view alone too big sends nothing")
    void withBlobLimits() {
        JsonObject small = new JsonObject();
        small.addProperty("v", 1);
        String kept = PlayerBackupSnapshot.withBlob(small.deepCopy(), new byte[10]);
        assertTrue(JsonParser.parseString(kept).getAsJsonObject().has("blob"));
        String dropped = PlayerBackupSnapshot.withBlob(small.deepCopy(), new byte[PlayerBackupSnapshot.MAX_BLOB_BYTES + 1]);
        assertFalse(JsonParser.parseString(dropped).getAsJsonObject().has("blob"));
        JsonObject huge = new JsonObject();
        huge.addProperty("pad", "x".repeat(PlayerBackupSnapshot.MAX_BODY_CHARS));
        assertNull(PlayerBackupSnapshot.withBlob(huge, null));
    }

    @Test
    @DisplayName("progress goes up with the items, and not at all when the advancements couldn't be read")
    void progressAttached() {
        JsonObject with = JsonParser.parseString(PlayerBackupSnapshot.finish(captured("survival", null), null,
            java.util.Map.of())).getAsJsonObject();
        assertEquals(2, with.getAsJsonObject("progress").getAsJsonObject("perks").getAsJsonObject("normal").get("health").getAsInt());
        JsonObject without = JsonParser.parseString(PlayerBackupSnapshot.finish(captured("survival", null), null, null))
            .getAsJsonObject();
        assertFalse(without.has("progress"));
        assertTrue(without.has("items"));
    }

    @Test
    @DisplayName("still too big without the blob: the progress goes next, the items never")
    void progressDroppedBeforeItems() {
        JsonObject body = new JsonObject();
        body.addProperty("items", "x".repeat(PlayerBackupSnapshot.MAX_BODY_CHARS - 100));
        JsonObject progress = new JsonObject();
        progress.addProperty("pad", "y".repeat(200));
        body.add("progress", progress);
        JsonObject sent = JsonParser.parseString(PlayerBackupSnapshot.withBlob(body, new byte[10])).getAsJsonObject();
        assertTrue(sent.has("items"));
        assertFalse(sent.has("progress"));
        assertFalse(sent.has("blob"));
    }

    @Test
    @DisplayName("a backup says which vault it is a copy of; a Free Play one never does")
    void vaultFieldTravelsOnlyWithRankedBackups() {
        JsonObject vault = new JsonObject();
        vault.addProperty("tag", "0123456789abcdef0123456789abcdef");
        PlayerBackupSnapshot.Captured plain = captured("survival|hard", null);
        assertFalse(JsonParser.parseString(PlayerBackupSnapshot.finish(plain, null, null)).getAsJsonObject().has("vault"));
        for (boolean freePlay : new boolean[] {false, true}) {
            PlayerBackupSnapshot.Meta meta = new PlayerBackupSnapshot.Meta("logout", "New World", "hard", freePlay, false,
                "0.2191.0", "survival|hard", vault);
            PlayerBackupSnapshot.Captured c = new PlayerBackupSnapshot.Captured(plain.uuid(), plain.name(), meta, plain.items(),
                plain.liveChest(), plain.playerdata(), plain.perks(), plain.takenAt(), plain.chests());
            JsonObject body = JsonParser.parseString(PlayerBackupSnapshot.finish(c, null, null)).getAsJsonObject();
            assertEquals(!freePlay, body.has("vault"));
        }
    }
}
