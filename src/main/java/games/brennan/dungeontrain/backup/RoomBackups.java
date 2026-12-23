package games.brennan.dungeontrain.backup;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeonperks.perks.PerksGate;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.client.VersionInfo;
import games.brennan.dungeontrain.compat.photo.album.KeptPictures;
import games.brennan.dungeontrain.data.PlayerDataPaths;
import games.brennan.dungeontrain.portal.tribute.TributeRoomStore;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * Keeps a copy of every live tribute room on the relay: each room as it is saved, and the rooms already on
 * this computer when their owner joins, visited or not.
 *
 * <p>Only the rooms of players here who allow internet features ({@link #allowed}), and only their own. A
 * saved room waits for {@link BackupDebounce}, then goes up; leaving or stopping sends it at once. What the
 * relay already has ({@link RoomBackupLedger}) is not sent again, so a room missed by a crash or an unreachable
 * relay is caught at the next join.</p>
 *
 * <p>Files are read on the room files' own IO thread, behind every write queued so far and never during one, one
 * file at a time: the server may be waiting there for a room to save. What is done with the bytes is on a thread of
 * its own, then {@link PlayerBackupSpool}'s workers. Never on the server thread. Test rooms are off the record.</p>
 */
public final class RoomBackups {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final String DIR = "room-backup-spool";
    static final String PATH = "/backup/room";
    /** Up to about 11 MB goes out, so a slow connection gets longer than an ordinary backup. */
    static final Duration SEND_TIMEOUT = Duration.ofMinutes(5);
    private static final int UUID_CHARS = 32;
    /** Changed when an upload starts saying more about the same room, so every room goes up once more. 2: recap. */
    static final String SENT_AS = "/2";
    private static final String SUFFIX = ".nbt";

    private static final RoomBackups INSTANCE = new RoomBackups(
        TributeRoomStore::directory, TributeRoomStore::runIo, worker(),
        new RoomBackupLedger(() -> PlayerDataPaths.root().resolve(RoomBackupLedger.FILE)), DungeonTrain::relayBaseUrl,
        KeptPictures::png, PlayerBackupSpool.httpSender(() -> DungeonTrain.relayBaseUrl() + PATH, SEND_TIMEOUT),
        () -> PlayerDataPaths.dir(DIR), body -> BackupProof.withProof(body, DungeonTrain.relayBaseUrl()));

    private record Player(String name, boolean hosted) {}

    private final Supplier<Path> rooms;
    private final Executor roomIo;
    /** One thread, so rooms go up in the order they were read. */
    private final Executor worker;
    private final RoomBackupLedger ledger;
    private final Supplier<String> relay;
    private final Function<String, Optional<byte[]>> png;
    private final PlayerBackupSpool spool;
    /** Players of this world who allow internet features. Kept after they leave, so what they left behind still goes. */
    private final Map<UUID, Player> allowed = new ConcurrentHashMap<>();
    /** Countdowns by {@link #idOf}, and which file each is of. Guarded by itself. */
    private final BackupDebounce debounce = new BackupDebounce();
    private final Map<UUID, String> changed = new HashMap<>();

    RoomBackups(Supplier<Path> rooms, Executor roomIo, Executor worker, RoomBackupLedger ledger, Supplier<String> relay,
                Function<String, Optional<byte[]>> png, PlayerBackupSpool.Sender sender, Supplier<Path> spoolDir,
                java.util.function.UnaryOperator<String> outgoing) {
        this.rooms = rooms;
        this.roomIo = roomIo;
        this.worker = worker;
        this.ledger = ledger;
        this.relay = relay;
        this.png = png;
        this.spool = new PlayerBackupSpool(spoolDir, body -> send(sender, body), outgoing, "Tribute room backup", this::mayGo);
    }

    private static Executor worker() {
        return Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "DungeonTrain-RoomBackup");
            thread.setDaemon(true);
            return thread;
        });
    }

    public static RoomBackups get() {
        return INSTANCE;
    }

    /** This game folder's id, as its rooms are filed under on the relay. */
    public String place() {
        return ledger.place();
    }

    /** {@code player}'s answer on internet features, known a moment after they join. With a yes, their rooms go up. */
    public void consent(UUID player, String name, boolean hosted, boolean granted) {
        if (!granted) {
            allowed.remove(player);
            return;
        }
        allowed.put(player, new Player(name == null ? "" : name, hosted));
        worker.execute(() -> filesOf(TributeRoomStore.dashless(player)).forEach(this::sendIfNew));
        spool.drain();
    }

    /** Room file {@code fileName} was just written. Any thread. */
    public void saved(String fileName) {
        UUID owner = ownerOf(fileName);
        if (owner == null || !allowed.containsKey(owner)) return;
        synchronized (debounce) {
            changed.put(idOf(fileName), fileName);
            debounce.changed(idOf(fileName), System.currentTimeMillis());
        }
    }

    /** Send each changed room whose countdown is over. */
    public void tick(long now) {
        List<String> due = new ArrayList<>();
        synchronized (debounce) {
            for (UUID id : debounce.due(now)) {
                debounce.ran(id, now);
                String file = changed.remove(id);
                if (file != null) due.add(file);
            }
        }
        due.forEach(this::sendIfNew);
    }

    /** {@code player} left: their changed rooms go now, whatever the countdown says, behind any save still queued. */
    public void left(UUID player) {
        roomIo.execute(() -> sendChanged(player));
    }

    /** Try again what the relay has not taken yet. */
    public void retry() {
        spool.drain();
    }

    /** The server stopped: wait, bounded, for the last rooms to reach the spool. Uploads go on, or at the next join. */
    public void stopped(Duration timeout) {
        // Behind a join's list still being made, then every room to be read, then everything read.
        CompletableFuture<Void> queued = CompletableFuture.runAsync(() -> {}, worker)
            .thenRunAsync(() -> List.copyOf(allowed.keySet()).forEach(this::sendChanged), roomIo)
            .thenRunAsync(() -> {}, roomIo)
            .thenRunAsync(() -> {}, worker);
        try {
            queued.get(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            LOGGER.warn("[DungeonTrain] Tribute rooms not all queued for the relay before the stop: {}", e.toString());
        }
        spool.awaitStores(timeout);
    }

    /** A world is starting: nobody in it has answered yet. */
    public void starting() {
        allowed.clear();
        synchronized (debounce) {
            changed.keySet().forEach(debounce::forget);
            changed.clear();
        }
    }

    // ---- room IO thread, then the worker -------------------------------------------

    /** Room IO thread. */
    private void sendChanged(UUID player) {
        List<String> files = new ArrayList<>();
        synchronized (debounce) {
            for (Map.Entry<UUID, String> e : List.copyOf(changed.entrySet())) {
                if (!player.equals(ownerOf(e.getValue()))) continue;
                debounce.ran(e.getKey(), System.currentTimeMillis());
                files.add(changed.remove(e.getKey()));
            }
        }
        files.forEach(this::sendIfNew);
    }

    /** {@code owner}'s live room files. One from before rooms were keyed goes first, so the room that replaced it is the newer copy. */
    private List<String> filesOf(String owner) {
        Path dir = rooms.get();
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(f -> f.getFileName().toString())
                .filter(n -> n.startsWith(owner) && ownerOf(n) != null)
                .sorted(java.util.Comparator.comparing((String n) -> keyOf(n) != null).thenComparing(n -> n)).toList();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Tribute rooms in {} not listed for the relay: {}", dir, e.toString());
            return List.of();
        }
    }

    /** Any thread: {@code fileName} is read behind what the room IO thread has queued, and sent from the worker. */
    private void sendIfNew(String fileName) {
        roomIo.execute(() -> read(fileName).ifPresent(bytes -> worker.execute(() -> sendIfNew(fileName, bytes))));
    }

    /** Room IO thread. */
    private Optional<byte[]> read(String fileName) {
        UUID owner = ownerOf(fileName);
        if (owner == null || !allowed.containsKey(owner)) return Optional.empty();
        try {
            Path file = rooms.get().resolve(fileName);
            return Files.isRegularFile(file) ? Optional.of(Files.readAllBytes(file)) : Optional.empty();
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Tribute room {} not read for the relay: {}", fileName, e.toString());
            return Optional.empty();
        }
    }

    /** Worker. */
    private void sendIfNew(String fileName, byte[] bytes) {
        UUID owner = ownerOf(fileName);
        Player player = owner == null ? null : allowed.get(owner);
        if (player == null) return;
        String sha = RoomBackupLedger.sha256(bytes) + SENT_AS;
        if (ledger.has(relay.get(), fileName, sha)) return;
        RoomBackupUpload.Sender who = new RoomBackupUpload.Sender(TributeRoomStore.dashless(owner), player.name(),
            player.hosted(), ledger.place(), String.valueOf(VersionInfo.VERSION));
        RoomBackupUpload.RoomFile file = new RoomBackupUpload.RoomFile(fileName, keyOf(fileName), bytes, sha);
        spool.submit(idOf(fileName), () -> RoomBackupUpload.body(who, file, png));
    }

    // ---- send worker -------------------------------------------------------------

    private int send(PlayerBackupSpool.Sender sender, String body) {
        int status = sender.send(body);
        JsonObject o = JsonParser.parseString(body).getAsJsonObject();
        String file = o.get("file").getAsString();
        if (status / 100 == 2) {
            ledger.taken(relay.get(), file, o.get("sha").getAsString());
        } else if (PlayerBackupSpool.isPermanent(status)) {
            LOGGER.warn("[DungeonTrain] Tribute room {} ({} bytes, {}) refused by the relay: HTTP {}. It is safe on this computer and is tried again at the next join.",
                file, o.get("bytes").getAsLong(), o.get("state").getAsString(), status);
        }
        return status;
    }

    /** Whether the player a waiting room belongs to allows internet features in this session. */
    private boolean mayGo(String body) {
        return games.brennan.dungeontrain.nap.NapWakeReports.mayGo(body, allowed::containsKey);
    }

    // ---- file names ----------------------------------------------------------------

    private static UUID idOf(String fileName) {
        return UUID.nameUUIDFromBytes(fileName.getBytes(StandardCharsets.UTF_8));
    }

    /** Whose live room {@code <uuid>.<key>.nbt} or {@code <uuid>.nbt} is; null for anything else, a Test room included. */
    static UUID ownerOf(String fileName) {
        if (!fileName.matches("[0-9a-f]{32}(\\.[a-z_]+)?\\.nbt") || PerksGate.TEST_PROFILE.equals(keyOf(fileName))) return null;
        return new UUID(Long.parseUnsignedLong(fileName.substring(0, 16), 16),
            Long.parseUnsignedLong(fileName.substring(16, UUID_CHARS), 16));
    }

    /** The key in {@code <uuid>.<key>.nbt}; null for a file from before rooms were keyed. */
    static String keyOf(String fileName) {
        int end = fileName.length() - SUFFIX.length();
        return end <= UUID_CHARS ? null : fileName.substring(UUID_CHARS + 1, end);
    }

    /** Test hook. */
    PlayerBackupSpool spool() {
        return spool;
    }
}
