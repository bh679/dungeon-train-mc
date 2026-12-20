package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The copy the relay gets before a run with early perks: whole or not at all, and never replaced by another. */
final class PerksStartBackupTest {

    private static final UUID PLAYER = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
    private static final String SLOT = "survival|hard";

    @TempDir
    Path dir;

    private final List<String> sent = new ArrayList<>();
    private final AtomicInteger status = new AtomicInteger(200);

    private PlayerBackupSpoolAccess relay() {
        return new PlayerBackupSpoolAccess(dir, body -> {
            sent.add(body);
            return status.get();
        }, body -> true);
    }

    private static CompoundTag chests(int items) {
        ListTag list = new ListTag();
        for (int i = 0; i < items; i++) {
            CompoundTag item = new CompoundTag();
            item.putByte("Slot", (byte) i);
            item.putString("id", "minecraft:diamond");
            item.putInt("count", 3);
            list.add(item);
        }
        CompoundTag root = new CompoundTag();
        root.put(SLOT, list);
        return root;
    }

    private static Map<String, PlayerProgressSnapshot.Advancements> earned(int count) {
        Set<ResourceLocation> ids = new java.util.HashSet<>();
        for (int i = 0; i < count; i++) ids.add(ResourceLocation.fromNamespaceAndPath("dungeontrain", "dungeon_train/some_rather_long_name_" + i));
        return Map.of("hard", new PlayerProgressSnapshot.Advancements(ids, Set.of(), Map.of(), false));
    }

    private static PerksStartBackup.Sources sources(CompoundTag chests, Map<String, PlayerProgressSnapshot.Advancements> advancements) {
        return new PerksStartBackup.Sources(id -> chests, id -> advancements, id -> Map.of("hard", Map.of("dungeontrain:health", 2)),
            id -> ChestsSnapshot.NONE);
    }

    private PerksStartBackup.Result send(PlayerBackupSpoolAccess relay, PerksStartBackup.Sources from, UUID start) {
        List<PerksStartBackup.Result> results = new ArrayList<>();
        new PerksStartBackup(relay.spool(), from).send(start, PLAYER, "AshSeven", "hard", SLOT, results::add);
        relay.awaitStores();
        assertEquals(1, results.size(), "told exactly once");
        return results.get(0);
    }

    @Test
    @DisplayName("the copy holds every Ender Chest, the advancements, the perks and the raw file, and no inventory")
    void whole() {
        assertEquals(PerksStartBackup.Result.SAVED, send(relay(), sources(chests(2), earned(3)), UUID.randomUUID()));
        JsonObject body = JsonParser.parseString(sent.get(0)).getAsJsonObject();
        assertEquals("perks_start", body.get("trigger").getAsString());
        assertEquals(PLAYER.toString().replace("-", ""), body.get("uuid").getAsString());
        assertEquals(SLOT, body.get("liveSlot").getAsString());
        assertFalse(body.get("freePlay").getAsBoolean());
        assertFalse(body.has("world"));
        JsonObject items = body.getAsJsonObject("items");
        assertEquals(2, items.getAsJsonObject("enderChests").getAsJsonArray(SLOT).size());
        for (String group : List.of("inventory", "armor", "offhand")) assertTrue(items.getAsJsonArray(group).isEmpty());
        JsonObject progress = body.getAsJsonObject("progress");
        assertEquals(3, progress.getAsJsonObject("advancements").getAsJsonObject("hard").getAsJsonArray("granted").size());
        assertEquals(2, progress.getAsJsonObject("perks").getAsJsonObject("hard").get("dungeontrain:health").getAsInt());
        assertTrue(body.has("blob") && body.has("seal"));
    }

    @Test
    @DisplayName("a player with nothing yet still gets a yes")
    void nothingYet() {
        var empty = new PerksStartBackup.Sources(id -> new CompoundTag(), id -> Map.of(), id -> Map.of(),
            id -> ChestsSnapshot.NONE);
        assertEquals(PerksStartBackup.Result.SAVED, send(relay(), empty, UUID.randomUUID()));
    }

    @Test
    @DisplayName("a chest or advancements that don't read: nothing is sent")
    void unreadable() {
        assertEquals(PerksStartBackup.Result.UNREADABLE, send(relay(), sources(null, earned(1)), UUID.randomUUID()));
        assertEquals(PerksStartBackup.Result.UNREADABLE, send(relay(), sources(chests(1), null), UUID.randomUUID()));
        assertTrue(sent.isEmpty());
    }

    @Test
    @DisplayName("advancements too large to send: not passed off as a whole copy")
    void tooLarge() {
        PerksStartBackup backup = new PerksStartBackup(relay().spool(), sources(chests(1), earned(9000)));
        assertNull(backup.build(PLAYER, "AshSeven", "hard", SLOT));
        assertNotNull(new PerksStartBackup(relay().spool(), sources(chests(1), earned(10))).build(PLAYER, "AshSeven", "hard", SLOT));
    }

    @Test
    @DisplayName("no answer keeps the copy for later; trying again replaces it; another start keeps both")
    void waits() {
        PlayerBackupSpoolAccess relay = relay();
        status.set(-1);
        UUID first = UUID.randomUUID();
        assertEquals(PerksStartBackup.Result.WAITING, send(relay, sources(chests(1), earned(1)), first));
        assertEquals(PerksStartBackup.Result.WAITING, send(relay, sources(chests(1), earned(1)), first));
        assertEquals(1, relay.waiting());
        assertEquals(PerksStartBackup.Result.WAITING, send(relay, sources(chests(2), earned(1)), UUID.randomUUID()));
        assertEquals(2, relay.waiting());
        status.set(200);
        assertEquals(2, relay.drainNow());
        assertEquals(0, relay.waiting());
    }

    @Test
    @DisplayName("a copy the relay refuses is not said to be waiting")
    void refused() {
        PlayerBackupSpoolAccess relay = relay();
        status.set(400);
        assertEquals(PerksStartBackup.Result.REFUSED, send(relay, sources(chests(1), earned(1)), UUID.randomUUID()));
        assertEquals(0, relay.waiting());
    }

    @Test
    @DisplayName("chests that don't read are said to be missing and never hold the run up")
    void keptChestsNeverBlock() {
        var from = new PerksStartBackup.Sources(id -> chests(2), id -> earned(1), id -> Map.of(),
            id -> new ChestsSnapshot(null, null));
        assertEquals(PerksStartBackup.Result.SAVED, send(relay(), from, UUID.randomUUID()));
        JsonObject sent = JsonParser.parseString(this.sent.get(0)).getAsJsonObject();
        assertEquals(2, sent.getAsJsonObject("chests").getAsJsonArray("notes").size());
        assertTrue(sent.has("blob"));
    }
}
