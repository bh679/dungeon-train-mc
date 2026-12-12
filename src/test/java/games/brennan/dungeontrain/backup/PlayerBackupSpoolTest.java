package games.brennan.dungeontrain.backup;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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

    @Test
    @DisplayName("with the relay hanging, every queued backup still reaches the spool before any send ends")
    void storeBeforeSend() throws Exception {
        CountDownLatch relayAnswers = new CountDownLatch(1);
        CountDownLatch firstSendStarted = new CountDownLatch(1);
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> {
            firstSendStarted.countDown();
            try {
                relayAnswers.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return -1;
        });
        try {
            spool.submit(UUID.randomUUID(), () -> "first");
            assertTrue(firstSendStarted.await(5, TimeUnit.SECONDS), "the first upload is under way and stuck");
            List<UUID> rest = new ArrayList<>();
            for (int i = 0; i < 20; i++) {
                UUID u = UUID.randomUUID();
                rest.add(u);
                spool.submit(u, () -> "body " + u);
            }
            assertTrue(spool.awaitStores(Duration.ofSeconds(5)), "stores don't wait for the stuck upload");
            for (UUID u : rest) assertTrue(Files.exists(dir.resolve(u + PlayerBackupSpool.SUFFIX)), "stored: " + u);
        } finally {
            relayAnswers.countDown();
        }
    }

    @Test
    @DisplayName("the stop's wait for stores is bounded")
    void awaitStoresIsBounded() {
        CountDownLatch release = new CountDownLatch(1);
        // Offline: the background send keeps the file, so it never races the temp folder's cleanup.
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> -1);
        try {
            spool.submit(UUID.randomUUID(), () -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return "slow";
            });
            long t = System.nanoTime();
            assertFalse(spool.awaitStores(Duration.ofMillis(200)));
            long ms = (System.nanoTime() - t) / 1_000_000;
            assertTrue(ms < 2_000, "returned after " + ms + " ms");
        } finally {
            release.countDown();
        }
        assertTrue(spool.awaitStores(Duration.ofSeconds(5)));
    }

    @Test
    @DisplayName("a newer backup stored while the older one uploads is kept")
    void newerBackupDuringUploadIsKept() throws Exception {
        UUID u = UUID.randomUUID();
        Path file = dir.resolve(u + PlayerBackupSpool.SUFFIX);
        PlayerBackupSpool[] self = new PlayerBackupSpool[1];
        self[0] = new PlayerBackupSpool(() -> dir, body -> {
            if (body.equals("old")) self[0].store(u, "new");
            return 200;
        });
        self[0].store(u, "old");
        self[0].drainNow();
        assertTrue(Files.exists(file));
        assertEquals("new", Files.readString(file));
    }

    @Test
    @DisplayName("the proof is added on the way out; the stored body is what is compared and deleted")
    void decoratedOnSend() throws Exception {
        List<String> sent = new ArrayList<>();
        PlayerBackupSpool spool = new PlayerBackupSpool(() -> dir, body -> { sent.add(body); return 200; },
            body -> body + "+proof");
        UUID u = UUID.randomUUID();
        spool.store(u, "body");
        assertEquals(1, spool.drainNow());
        assertEquals(List.of("body+proof"), sent);
        assertFalse(Files.exists(dir.resolve(u + PlayerBackupSpool.SUFFIX)));
    }
}
