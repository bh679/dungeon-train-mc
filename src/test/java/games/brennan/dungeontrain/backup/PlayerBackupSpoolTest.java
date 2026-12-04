package games.brennan.dungeontrain.backup;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PlayerBackupSpoolTest {

    @TempDir
    Path dir;

    @Test
    @DisplayName("a newer backup replaces the waiting one; a 2xx deletes it")
    void replaceThenSend() throws Exception {
        List<String> sent = new ArrayList<>();
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> { sent.add(body); return 200; });
        UUID u = UUID.randomUUID();
        assertTrue(spool.store(u, "old"));
        assertTrue(spool.store(u, "new"));
        assertEquals(1, spool.drainNow());
        assertEquals(List.of("new"), sent);
        assertFalse(Files.exists(dir.resolve(u + PlayerBackupSpool.SUFFIX)));
    }

    @Test
    @DisplayName("offline, 5xx, 404 and 429 keep the file; other 4xx drop it")
    void keepOrDrop() throws Exception {
        AtomicInteger status = new AtomicInteger(-1);
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> status.get());
        UUID u = UUID.randomUUID();
        Path file = dir.resolve(u + PlayerBackupSpool.SUFFIX);
        spool.store(u, "body");
        for (int s : new int[] {-1, 500, 503, 404, 429, 408}) {
            status.set(s);
            assertEquals(0, spool.drainNow());
            assertTrue(Files.exists(file), "kept on " + s);
        }
        status.set(400);
        spool.drainNow();
        assertFalse(Files.exists(file));
    }

    @Test
    @DisplayName("an empty or missing spool sends nothing")
    void emptySpool() {
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir.resolve("missing"), body -> 200);
        assertEquals(0, spool.drainNow());
    }
}
