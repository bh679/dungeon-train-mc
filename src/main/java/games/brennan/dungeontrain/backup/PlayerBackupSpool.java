package games.brennan.dungeontrain.backup;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import org.slf4j.Logger;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/**
 * Holds player backups on disk until the relay has them, one file per player.
 *
 * <p>Not {@code RelayOutbox}: that is one JSON file rewritten on every enqueue with a 500-item cap,
 * and these bodies run to hundreds of KB. Here a newer backup simply replaces a player's waiting one
 * (only the latest matters), the upload runs on its own single thread, and a failed one stays on disk
 * for the next try: after the next backup, or when a world next starts. Nothing here blocks the
 * server thread, so Save &amp; Quit is never held up by the network.</p>
 *
 * <p>A 4xx other than 408/429 means the relay will never take this body; it is dropped so it can't
 * wedge the spool. Anything else (offline, 5xx, a relay without the route yet) keeps it.</p>
 */
public final class PlayerBackupSpool {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String DIR = "backup-spool";
    static final String SUFFIX = ".json";
    static final String PATH = "/backup/player";

    /** Sends one body; returns the HTTP status, or -1 when it never got an answer. */
    interface Sender {
        int send(String body);
    }

    private static final PlayerBackupSpool INSTANCE = new PlayerBackupSpool(
        () -> PlayerDataPaths.dir(DIR), httpSender(() -> DungeonTrain.relayBaseUrl() + PATH));

    public static PlayerBackupSpool get() {
        return INSTANCE;
    }

    private final Supplier<Path> dir;
    private final Sender sender;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DungeonTrain-PlayerBackup");
        t.setDaemon(true);
        return t;
    });

    PlayerBackupSpool(Supplier<Path> dir, Sender sender) {
        this.dir = dir;
        this.sender = sender;
    }

    /**
     * Build {@code uuid}'s backup on the worker (a null body skips it), store it as their waiting one
     * (replacing any older one) and try to send everything waiting. The caller never touches disk.
     */
    public void submit(UUID uuid, Supplier<String> body) {
        worker.execute(() -> {
            String b;
            try {
                b = body.get();
            } catch (RuntimeException e) {
                LOGGER.warn("[DungeonTrain] Player backup for {} couldn't be built: {}", uuid, e.toString());
                return;
            }
            if (b != null && store(uuid, b)) drainNow();
        });
    }

    /** Try to send whatever is waiting, off-thread. */
    public void drain() {
        worker.execute(this::drainNow);
    }

    boolean store(UUID uuid, String body) {
        try {
            Path d = dir.get();
            Files.createDirectories(d);
            Path target = d.resolve(uuid + SUFFIX);
            Path tmp = d.resolve(uuid + SUFFIX + ".tmp");
            Files.writeString(tmp, body, StandardCharsets.UTF_8);
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Player backup for {} couldn't be written to the spool: {}", uuid, e.toString());
            return false;
        }
    }

    /** Send every waiting backup once. Returns how many the relay took. Package-private for tests. */
    int drainNow() {
        List<Path> waiting = new ArrayList<>();
        Path d = dir.get();
        if (!Files.isDirectory(d)) return 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(d, "*" + SUFFIX)) {
            files.forEach(waiting::add);
        } catch (IOException e) {
            LOGGER.debug("[DungeonTrain] Player backup spool unreadable: {}", e.toString());
            return 0;
        }
        int sent = 0;
        for (Path file : waiting) {
            String body;
            try {
                body = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                continue;
            }
            int status = sender.send(body);
            if (status / 100 == 2) {
                sent++;
                deleteIfUnchanged(file, body);
                LOGGER.info("[DungeonTrain] Player backup {} sent to the relay", file.getFileName());
            } else if (isPermanent(status)) {
                deleteIfUnchanged(file, body);
                LOGGER.warn("[DungeonTrain] Player backup {} refused by the relay (HTTP {}); dropped",
                    file.getFileName(), status);
            } else {
                LOGGER.debug("[DungeonTrain] Player backup {} kept for later (HTTP {})", file.getFileName(), status);
            }
        }
        return sent;
    }

    static boolean isPermanent(int status) {
        return status >= 400 && status < 500 && status != 404 && status != 408 && status != 429;
    }

    /** A newer backup may have replaced the file while this one was in flight: keep that one. */
    private static void deleteIfUnchanged(Path file, String sent) {
        try {
            if (Files.readString(file, StandardCharsets.UTF_8).equals(sent)) Files.deleteIfExists(file);
        } catch (IOException ignored) {
            // already gone
        }
    }

    static Sender httpSender(Supplier<String> url) {
        HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
        return body -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url.get()))
                    .timeout(Duration.ofSeconds(30))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
                return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1;
            } catch (IOException | RuntimeException e) {
                LOGGER.debug("[DungeonTrain] Player backup upload failed: {}", e.toString());
                return -1;
            }
        };
    }
}
