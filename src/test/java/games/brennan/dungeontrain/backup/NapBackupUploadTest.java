package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import games.brennan.dungeontrain.nap.NapSnapshot;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** {@link NapBackupUpload}: the body the relay's {@code POST /backup/nap} takes, and what goes to the spool. */
final class NapBackupUploadTest {

    @TempDir
    Path dir;

    private static NapSnapshot nap(boolean cheated) {
        return new NapSnapshot(UUID.randomUUID(), 1765600000000L, "0.2354.0", "World 1", new CompoundTag(),
            0, 1, "", 1, 1, cheated, "hard");
    }

    @Test
    @DisplayName("the body carries the file byte for byte and the index fields")
    void body() {
        UUID player = UUID.fromString("7b7774bd-61fc-44b5-9b8b-3f38ce70a443");
        NapSnapshot n = nap(true);
        byte[] file = {0x1f, (byte) 0x8b, 1, 2, 3};
        JsonObject o = JsonParser.parseString(NapBackupUpload.body(player, "Ash", "free_play-hard", n,
            NapBackupUpload.TRIGGER_CRASH_NAP, file)).getAsJsonObject();
        assertEquals(1, o.get("v").getAsInt());
        assertEquals("7b7774bd61fc44b59b8b3f38ce70a443", o.get("uuid").getAsString());
        assertEquals("Ash", o.get("name").getAsString());
        assertEquals("free_play-hard", o.get("slot").getAsString());
        assertEquals(n.napId().toString(), o.get("napId").getAsString());
        assertEquals(1765600000000L, o.get("savedAt").getAsLong());
        assertEquals("0.2354.0", o.get("modVersion").getAsString());
        assertTrue(o.get("cheated").getAsBoolean());
        assertEquals("crash_nap", o.get("trigger").getAsString());
        assertArrayEquals(file, Base64.getDecoder().decode(o.get("blob").getAsString()));
        assertEquals(10, o.size(), "nothing else: never the install key or the applied list");
    }

    @Test
    @DisplayName("each nap is its own spool file, kept until sent; an oversized nap is skipped")
    void spoolsPerNap() throws Exception {
        List<String> sent = new ArrayList<>();
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> -1,
            java.util.function.UnaryOperator.identity(), "Nap backup");
        UUID player = UUID.randomUUID();
        NapSnapshot a = nap(false), b = nap(false);
        NapBackupUpload.submit(spool, player, "Ash", "survival-hard", a, NapBackupUpload.TRIGGER_NAP, new byte[] {1});
        NapBackupUpload.submit(spool, player, "Ash", "survival-hard", b, NapBackupUpload.TRIGGER_NAP, new byte[] {2});
        NapBackupUpload.submit(spool, player, "Ash", "survival-hard", nap(false), NapBackupUpload.TRIGGER_NAP,
            new byte[NapBackupUpload.MAX_FILE_BYTES + 1]);
        assertTrue(spool.awaitStores(Duration.ofSeconds(5)));
        try (Stream<Path> files = Files.list(dir)) {
            List<String> names = files.map(p -> p.getFileName().toString()).filter(s -> s.endsWith(".json")).sorted().toList();
            assertEquals(Stream.of(a.napId() + ".json", b.napId() + ".json").sorted().toList(), names,
                "two naps, two files (offline: kept); the oversized one never spooled");
        }
        PlayerBackupSpool online = new PlayerBackupSpool(() -> dir, body -> { sent.add(body); return 200; });
        assertEquals(2, online.drainNow());
        assertFalse(Files.exists(dir.resolve(a.napId() + ".json")));
        assertEquals(2, sent.size());
    }

    @Test
    @DisplayName("a Test mode nap is never spooled, so never sent")
    void testModeStaysHome() throws Exception {
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> -1,
            java.util.function.UnaryOperator.identity(), "Nap backup");
        NapBackupUpload.submit(spool, UUID.randomUUID(), "Ash", "survival-perktest", nap(false), NapBackupUpload.TRIGGER_NAP, new byte[] {1});
        assertTrue(spool.awaitStores(Duration.ofSeconds(5)));
        try (Stream<Path> files = Files.exists(dir) ? Files.list(dir) : Stream.empty()) {
            assertEquals(0, files.count());
        }
    }
}
