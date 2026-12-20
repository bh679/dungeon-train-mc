package games.brennan.dungeontrain.backup;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.data.InstallKey;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link PlayerBackupCheck}: the seal on a waiting player backup, and what the game says as it sends it. */
final class PlayerBackupCheckTest {

    private static final long TAKEN = 1_796_969_008_725L;

    private static final ResourceLocation MINED = ResourceLocation.parse("minecraft:story/mine_stone");

    @TempDir Path keyDir;
    @TempDir Path spoolDir;
    private final UUID player = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        InstallKey.useDirectoryForTests(keyDir);
    }

    @AfterEach
    void tearDown() {
        InstallKey.resetForTests();
    }

    /** A real body, with the characters that could read back differently: quotes, unicode, html, escapes. */
    private String body() {
        CompoundTag sword = new CompoundTag();
        sword.putByte("Slot", (byte) 3);
        sword.putString("id", "minecraft:diamond_sword");
        sword.putInt("count", 1);
        CompoundTag parts = new CompoundTag();
        parts.putString("minecraft:custom_name", "{\"text\":\"L'épée <b>剑</b> & \\\\ 🚂\"}");
        parts.putDouble("speed", 1.0E-7);
        sword.put("components", parts);
        ListTag chest = new ListTag();
        chest.add(sword);
        JsonObject items = new JsonObject();
        items.addProperty("schemaVersion", "1.0");
        items.add("inventory", new JsonArray());
        items.add("armor", new JsonArray());
        items.add("offhand", new JsonArray());
        items.addProperty("xpLevels", 27);
        PlayerBackupSnapshot.Meta meta = new PlayerBackupSnapshot.Meta("logout", "Monde été =<1>", "hard", false, false,
            "0.2496.0", "survival|hard");
        CompoundTag playerdata = new CompoundTag();
        playerdata.putString("probe", "playerdata");
        return PlayerBackupSnapshot.finish(
            new PlayerBackupSnapshot.Captured(player, "José", meta, items, chest, playerdata,
                Map.of("hard", Map.of("health", 2)), TAKEN, ChestsSnapshot.NONE), null,
            Map.of("hard", new PlayerProgressSnapshot.Advancements(Set.of(MINED), Set.of(), Map.of(), false)));
    }

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    private static String check(String waiting) {
        return json(PlayerBackupCheck.mark(waiting)).get("fileCheck").getAsString();
    }

    @Test
    @DisplayName("an untouched copy is ok, after a restart too, and goes up as it was made")
    void untouched() {
        String waiting = PlayerBackupCheck.seal(player, body());
        InstallKey.useDirectoryForTests(keyDir); // forget the key: it is read back from disk
        JsonObject sent = json(PlayerBackupCheck.mark(waiting));
        assertEquals("ok", sent.remove("fileCheck").getAsString());
        assertEquals(json(body()), sent, "the seal stays here; nothing else changes");
        assertEquals(TAKEN, sent.get("takenAt").getAsLong());
    }

    @Test
    @DisplayName("progress goes up with the items, and editing it is caught")
    void progress() {
        String waiting = PlayerBackupCheck.seal(player, body());
        JsonObject sent = json(PlayerBackupCheck.mark(waiting));
        assertEquals("ok", sent.get("fileCheck").getAsString());
        JsonObject perks = sent.getAsJsonObject("progress").getAsJsonObject("perks").getAsJsonObject("hard");
        assertEquals(2, perks.get("health").getAsInt());
        assertTrue(sent.getAsJsonObject("progress").getAsJsonObject("advancements").has("hard"));

        JsonObject edited = json(waiting);
        edited.getAsJsonObject("progress").getAsJsonObject("perks").getAsJsonObject("hard").addProperty("health", 99);
        assertEquals("changed", check(edited.toString()));
    }

    @Test
    @DisplayName("a copy too big for its raw data is still ok")
    void withoutBlob() {
        JsonObject o = json(body());
        o.remove("blob");
        String kept = PlayerBackupSnapshot.withBlob(o, new byte[PlayerBackupSnapshot.MAX_BLOB_BYTES + 1]);
        assertFalse(json(kept).has("blob"));
        assertEquals("ok", check(PlayerBackupCheck.seal(player, kept)));
    }

    @Test
    @DisplayName("reformatting the file is not an edit")
    void reformatted() {
        JsonObject o = json(PlayerBackupCheck.seal(player, body()));
        String pretty = new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(o);
        assertEquals("ok", check(pretty));
    }

    @Test
    @DisplayName("any edit is changed")
    void edited() {
        String good = PlayerBackupCheck.seal(player, body());
        for (Consumer<JsonObject> edit : List.<Consumer<JsonObject>>of(
                o -> o.getAsJsonObject("items").addProperty("xpLevels", 900),
                o -> o.getAsJsonObject("items").getAsJsonObject("enderChests").getAsJsonArray("survival|hard")
                    .get(0).getAsJsonObject().addProperty("count", 64),
                o -> o.getAsJsonObject("items").getAsJsonArray("inventory").add(new JsonObject()),
                o -> o.addProperty("freePlay", true), o -> o.addProperty("world", "other"),
                o -> o.addProperty("takenAt", TAKEN + 1), o -> o.remove("takenAt"), o -> o.remove("blob"),
                o -> o.addProperty("uuid", UUID.randomUUID().toString().replace("-", "")), o -> o.remove("uuid"),
                o -> o.addProperty("uuid", "x"), o -> o.addProperty("seal", "00"), o -> o.addProperty("seal", ""),
                o -> o.addProperty("fileCheck", "ok"))) {
            JsonObject o = json(good);
            edit.accept(o);
            assertEquals("changed", check(o.toString()), o.toString().substring(0, 120));
        }
    }

    @Test
    @DisplayName("a copy without a seal is unsealed, whatever it says, with or without an install key")
    void unsealed() {
        JsonObject o = json(body());
        assertEquals("unsealed", check(o.toString()));
        PlayerBackupCheck.seal(player, body()); // makes the key
        o.addProperty("fileCheck", "ok");
        assertEquals("unsealed", check(o.toString()));
    }

    @Test
    @DisplayName("what can't be read is passed on as it is; no body stays no body")
    void unreadable() {
        assertEquals("{broken", PlayerBackupCheck.mark("{broken"));
        assertEquals("[]", PlayerBackupCheck.mark("[]"));
        assertNull(PlayerBackupCheck.seal(player, null));
    }

    @Test
    @DisplayName("offline it waits untouched; once the relay answers every copy goes up, an older build's too")
    void throughTheSpool() throws Exception {
        List<String> sent = new ArrayList<>();
        int[] answer = {-1};
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> spoolDir, b -> {
            sent.add(b);
            return answer[0];
        }, PlayerBackupCheck::mark);
        String waiting = PlayerBackupCheck.seal(player, body());
        Path file = spoolDir.resolve(player + PlayerBackupSpool.SUFFIX);
        Path older = spoolDir.resolve(UUID.randomUUID() + PlayerBackupSpool.SUFFIX);
        spool.store(player, waiting);
        Files.writeString(older, body());
        assertEquals(0, spool.drainNow());
        assertEquals(waiting, Files.readString(file), "the stored copy is never rewritten");

        answer[0] = 200;
        sent.clear();
        assertEquals(2, spool.drainNow());
        assertEquals(List.of("ok", "unsealed"),
            sent.stream().map(s -> json(s).get("fileCheck").getAsString()).sorted().toList());
        assertFalse(Files.exists(file) || Files.exists(older));
        assertTrue(sent.stream().noneMatch(s -> json(s).has("seal")));
    }
}
