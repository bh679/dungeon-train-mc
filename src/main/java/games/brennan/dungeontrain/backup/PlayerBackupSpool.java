package games.brennan.dungeontrain.backup;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.nap.NapUploadCheck;
import games.brennan.dungeontrain.nap.NapWakeReports;
import org.jetbrains.annotations.Nullable;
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
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Predicate;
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
 * <p><b>Store before send.</b> Building and storing run on one thread, sending on another, so a
 * backup reaches the disk at once even while an upload to an unreachable relay waits out its timeouts
 * (8 s connect, 30 s request). When a dedicated server stops with many players, every logout backup is
 * stored before any of them is sent; {@link #awaitStores} lets the stop wait (bounded) for the stores,
 * never for the network. A store and the after-upload delete share {@link #fileLock}, so a newer backup
 * landing mid-upload is never deleted as the one just sent.</p>
 *
 * <p>A 4xx other than 408/429 means the relay will never take this body; it is dropped so it can't
 * wedge the spool. Anything else (offline, 5xx, a relay without the route yet) keeps it.</p>
 *
 * <p>Player backups are sealed as they are stored and checked as they are sent ({@link PlayerBackupCheck}).</p>
 *
 * <p>{@link #naps()} is a second spool on the same machinery for nap backups ({@link NapBackupUpload}):
 * its own folder and route, keyed by napId, so one nap never replaces another. {@link RoomBackups} has one
 * for tribute rooms, keyed by room.</p>
 */
public final class PlayerBackupSpool {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String DIR = "backup-spool";
    static final String SUFFIX = ".json";
    static final String PATH = "/backup/player";
    static final String PERKS_START_DIR = "perks-start-backup-spool";
    static final String NAP_DIR = "nap-backup-spool";
    static final String NAP_PATH = "/backup/nap";
    static final String NAP_WAKE_DIR = "nap-wake-spool";
    static final String NAP_WAKE_PATH = "/nap-wake";

    /** Sends one body; returns the HTTP status, or -1 when it never got an answer. */
    interface Sender {
        int send(String body);
    }

    private static final PlayerBackupSpool INSTANCE = new PlayerBackupSpool(
        () -> PlayerDataPaths.dir(DIR),
        // The answer may carry the number the relay gave this copy's vault (vault/VaultWatch).
        httpSender(() -> DungeonTrain.relayBaseUrl() + PATH, Duration.ofSeconds(30),
            games.brennan.dungeontrain.vault.VaultWatch::answered),
        body -> BackupProof.withProof(PlayerBackupCheck.mark(body), DungeonTrain.relayBaseUrl()), "Player backup");

    private static final PlayerBackupSpool PERKS_STARTS = new PlayerBackupSpool(
        () -> PlayerDataPaths.dir(PERKS_START_DIR), httpSender(() -> DungeonTrain.relayBaseUrl() + PATH),
        body -> BackupProof.withProof(PlayerBackupCheck.mark(body), DungeonTrain.relayBaseUrl()), "Perks start backup");

    private static final PlayerBackupSpool NAPS = new PlayerBackupSpool(
        () -> PlayerDataPaths.dir(NAP_DIR), httpSender(() -> DungeonTrain.relayBaseUrl() + NAP_PATH),
        body -> BackupProof.withProof(NapUploadCheck.mark(body), DungeonTrain.relayBaseUrl()), "Nap backup");

    private static final PlayerBackupSpool NAP_WAKES = new PlayerBackupSpool(
        () -> PlayerDataPaths.dir(NAP_WAKE_DIR),
        httpSender(() -> DungeonTrain.relayBaseUrl() + NAP_WAKE_PATH, Duration.ofSeconds(30), NapWakeReports::answered),
        body -> BackupProof.withProof(body, DungeonTrain.relayBaseUrl()), "Nap wake",
        body -> NapWakeReports.mayGo(body, NetworkConsentMirror::isGranted));

    public static PlayerBackupSpool get() {
        return INSTANCE;
    }

    /**
     * Player backups a perks tester's game took before a run with early perks, before the launch: one waiting file per start
     * under {@code dungeontrain/perks-start-backup-spool/}, so no later backup ever replaces one.
     */
    public static PlayerBackupSpool perksStarts() {
        return PERKS_STARTS;
    }

    /** The nap backup spool: one waiting file per napId under {@code dungeontrain/nap-backup-spool/}. */
    public static PlayerBackupSpool naps() {
        return NAPS;
    }

    /** Wakes the relay has yet to hear of ({@link NapWakeReports}): one file per napId under {@code dungeontrain/nap-wake-spool/}. */
    public static PlayerBackupSpool napWakes() {
        return NAP_WAKES;
    }

    private final Supplier<Path> dir;
    private final java.util.function.UnaryOperator<String> outgoing;
    private final Sender sender;
    /** Whether a waiting body may be sent right now; one that may not stays for a later drain. */
    private final Predicate<String> mayGo;
    /** What one body is, for the log ("Player backup", "Nap backup"). */
    private final String label;
    private final ExecutorService storeWorker;
    private final ExecutorService sendWorker;
    /** A drain is queued and not yet started (a store during a running drain queues one more). */
    private final AtomicBoolean drainQueued = new AtomicBoolean();
    /** Backups submitted and not yet stored (or skipped). */
    private final AtomicInteger storesWaiting = new AtomicInteger();
    /** Held for a spool file's replace and for the compare-and-delete after an upload; never across a send. */
    private final Object fileLock = new Object();
    /** Who waits to hear whether the relay took one exact body, by player. */
    private final Map<UUID, Watch> watches = new ConcurrentHashMap<>();

    private record Watch(String body, Consumer<Boolean> onResult) {}

    private static ExecutorService daemon(String name) {
        return Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    PlayerBackupSpool(Supplier<Path> dir, Sender sender) {
        this(dir, sender, java.util.function.UnaryOperator.identity());
    }

    /** {@code outgoing} decorates a stored body just before it is sent (the owner proof); the spool keeps the stored one. */
    PlayerBackupSpool(Supplier<Path> dir, Sender sender, java.util.function.UnaryOperator<String> outgoing) {
        this(dir, sender, outgoing, "Player backup");
    }

    PlayerBackupSpool(Supplier<Path> dir, Sender sender, java.util.function.UnaryOperator<String> outgoing, String label) {
        this(dir, sender, outgoing, label, body -> true);
    }

    PlayerBackupSpool(Supplier<Path> dir, Sender sender, java.util.function.UnaryOperator<String> outgoing, String label,
                      Predicate<String> mayGo) {
        this.mayGo = mayGo;
        this.dir = dir;
        this.sender = sender;
        this.outgoing = outgoing;
        this.label = label;
        // "Player backup" -> DungeonTrain-PlayerBackup-Store, as before the nap spool existed.
        StringBuilder name = new StringBuilder("DungeonTrain-");
        for (String w : label.split(" ")) {
            if (!w.isEmpty()) name.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        String thread = name.toString();
        this.storeWorker = daemon(thread + "-Store");
        this.sendWorker = daemon(thread + "-Send");
    }

    /**
     * Build {@code uuid}'s backup on the store worker (a null body skips it), store it as their waiting
     * one (replacing any older one), then ask the send worker to send everything waiting. The caller
     * never touches disk.
     */
    public void submit(UUID uuid, Supplier<String> body) {
        submit(uuid, body, null);
    }

    /**
     * As {@link #submit(UUID, Supplier)}, then tells {@code onResult} once how the first try at sending
     * this very backup went: true when the relay took it (2xx). A backup kept for a later try counts as
     * false. Runs off the server thread; never for an older backup that was still waiting. When a newer
     * backup replaces this one, that one's own {@code onResult} is told instead, or this one if it has none.
     */
    public void submit(UUID uuid, Supplier<String> body, @Nullable Consumer<Boolean> onResult) {
        storesWaiting.incrementAndGet();
        try {
            storeWorker.execute(() -> {
                try {
                    storeOne(uuid, body, onResult);
                } finally {
                    storesWaiting.decrementAndGet();
                }
            });
        } catch (RejectedExecutionException e) {
            storesWaiting.decrementAndGet();
            LOGGER.warn("[DungeonTrain] {} for {} couldn't be queued: {}", label, uuid, e.toString());
            report(uuid, onResult, false);
        }
    }

    private void storeOne(UUID uuid, Supplier<String> body, @Nullable Consumer<Boolean> onResult) {
        String b;
        try {
            b = body.get();
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} for {} couldn't be built: {}", label, uuid, e.toString());
            report(uuid, onResult, false);
            return;
        }
        if (b == null) {
            report(uuid, onResult, false);
            return;
        }
        // Before the store: a drain already running may send the file the moment it lands.
        Watch watch = watches.compute(uuid, (id, older) -> onResult != null ? new Watch(b, onResult)
            : older == null ? null : new Watch(b, older.onResult()));
        if (store(uuid, b)) {
            drain();
            return;
        }
        if (watch != null && watches.remove(uuid, watch)) report(uuid, watch.onResult(), false);
    }

    /** Tell whoever waits for exactly this body whether the relay took it. */
    private void tried(Path file, String body, boolean taken) {
        String name = file.getFileName().toString();
        UUID uuid;
        try {
            uuid = UUID.fromString(name.substring(0, name.length() - SUFFIX.length()));
        } catch (IllegalArgumentException e) {
            return; // not a file this spool wrote
        }
        Watch watch = watches.get(uuid);
        if (watch == null || !watch.body().equals(body) || !watches.remove(uuid, watch)) return;
        report(uuid, watch.onResult(), taken);
    }

    private void report(UUID uuid, @Nullable Consumer<Boolean> onResult, boolean taken) {
        if (onResult == null) return;
        try {
            onResult.accept(taken);
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} for {}: the result callback failed", label, uuid, e);
        }
    }

    /** Try to send whatever is waiting, on the send worker. At most one drain waits to start. */
    public void drain() {
        if (!drainQueued.compareAndSet(false, true)) return;
        try {
            sendWorker.execute(() -> {
                drainQueued.set(false);
                drainNow();
            });
        } catch (RejectedExecutionException e) {
            drainQueued.set(false);
        }
    }

    /**
     * Wait at most {@code timeout} for every backup submitted so far to reach the spool (not the relay).
     * True when they all did. Called as the server stops, after the last logout backup is submitted.
     */
    public boolean awaitStores(Duration timeout) {
        CountDownLatch marker = new CountDownLatch(1);
        try {
            storeWorker.execute(marker::countDown);
        } catch (RejectedExecutionException e) {
            return storesWaiting.get() == 0;
        }
        try {
            if (marker.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) return true;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        LOGGER.warn("[DungeonTrain] {} {}(s) still not written to the spool after {} ms; going on without them",
            storesWaiting.get(), label, timeout.toMillis());
        return false;
    }

    /** Test hook: wait for the sends asked for so far. */
    void awaitSends(Duration timeout) {
        try {
            sendWorker.submit(() -> { }).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean store(UUID uuid, String body) {
        try {
            Path d = dir.get();
            Files.createDirectories(d);
            Path target = d.resolve(uuid + SUFFIX);
            Path tmp = d.resolve(uuid + SUFFIX + ".tmp");
            Files.writeString(tmp, body, StandardCharsets.UTF_8);
            synchronized (fileLock) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            }
            return true;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] {} for {} couldn't be written to the spool: {}", label, uuid, e.toString());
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
            LOGGER.debug("[DungeonTrain] {} spool unreadable: {}", label, e.toString());
            return 0;
        }
        waiting.sort(Comparator.comparingLong(PlayerBackupSpool::storedAt)); // the relay keeps them in arrival order
        int sent = 0;
        for (Path file : waiting) {
            String body;
            try {
                body = Files.readString(file, StandardCharsets.UTF_8);
            } catch (IOException e) {
                continue;
            }
            if (!mayGo.test(body)) continue;
            int status = sender.send(outgoing.apply(body));
            boolean taken = status / 100 == 2;
            if (taken) {
                sent++;
                deleteIfUnchanged(file, body);
                LOGGER.info("[DungeonTrain] {} {} sent to the relay", label, file.getFileName());
            } else if (isPermanent(status)) {
                deleteIfUnchanged(file, body);
                LOGGER.warn("[DungeonTrain] {} {} refused by the relay (HTTP {}); dropped",
                    label, file.getFileName(), status);
            } else {
                LOGGER.debug("[DungeonTrain] {} {} kept for later (HTTP {})", label, file.getFileName(), status);
            }
            tried(file, body, taken);
        }
        return sent;
    }

    private static long storedAt(Path file) {
        try {
            return Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return Long.MAX_VALUE;
        }
    }

    /** Is the backup submitted as {@code id} on disk, still to be sent? */
    boolean isWaiting(UUID id) {
        return Files.isRegularFile(dir.get().resolve(id + SUFFIX));
    }

    static boolean isPermanent(int status) {
        return status >= 400 && status < 500 && status != 404 && status != 408 && status != 429;
    }

    /** A newer backup may have replaced the file while this one was in flight: keep that one. */
    private void deleteIfUnchanged(Path file, String sent) {
        synchronized (fileLock) {
            try {
                if (Files.readString(file, StandardCharsets.UTF_8).equals(sent)) Files.deleteIfExists(file);
            } catch (IOException ignored) {
                // already gone
            }
        }
    }

    static Sender httpSender(Supplier<String> url) {
        return httpSender(url, Duration.ofSeconds(30));
    }

    /** {@code timeout}: how long one body may take, sending it included. */
    static Sender httpSender(Supplier<String> url, Duration timeout) {
        return httpSender(url, timeout, null);
    }

    /** As above; {@code onTaken}, when given, is handed each body the relay took (2xx) and its answer. */
    static Sender httpSender(Supplier<String> url, Duration timeout, @Nullable java.util.function.BiConsumer<String, String> onTaken) {
        HttpClient http = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(8))
            .build();
        return body -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(URI.create(url.get()))
                    .timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
                if (onTaken == null) return http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
                HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() / 100 == 2) {
                    try {
                        onTaken.accept(body, resp.body());
                    } catch (RuntimeException e) {
                        LOGGER.debug("[DungeonTrain] Backup answer from {} not read: {}", url.get(), e.toString());
                    }
                }
                return resp.statusCode();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return -1;
            } catch (IOException | RuntimeException e) {
                LOGGER.debug("[DungeonTrain] Backup upload to {} failed: {}", url.get(), e.toString());
                return -1;
            }
        };
    }
}
