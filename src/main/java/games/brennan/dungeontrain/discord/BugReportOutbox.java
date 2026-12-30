package games.brennan.dungeontrain.discord;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.logrequest.LogRequestManager;
import games.brennan.dungeontrain.net.BugReportLogsPacket.LogBlob;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Durable outbox for bug reports whose Discord upload failed (the relay was down or unreachable).
 * Discord Presence's own resend queue deliberately skips multipart file posts, so without this a
 * report sent during an outage was simply lost.
 *
 * <p>The logs are already on disk ({@link BugReportLogStore}'s per-submission folder), so an entry
 * only points at that folder plus the chosen option and system info. Entries live in
 * {@code <gameDir>/logs/bug-report-outbox.json} (tmp file + atomic move) and survive a restart.</p>
 *
 * <p>Discord Presence posts as a {@link ServerPlayer}, so an entry is retried only while its owner is
 * online: every {@value #FLUSH_INTERVAL_TICKS} ticks and on login, at most one post in flight across
 * the server, oldest first, with a growing delay between tries. A report is written here before its
 * first upload and removed once it lands, so quitting mid-upload can't lose it. A landed post tells the player in chat
 * (and pings the developer for a requested upload); an entry older than {@link #MAX_AGE_MS} or whose
 * folder is gone is dropped. Best-effort throughout: nothing here throws into game logic.</p>
 *
 * <p>While the internet is off (consent withdrawn) nothing is read. A due report's logs are read off
 * the server thread ({@link #READER}); only the post itself, which needs the {@link ServerPlayer},
 * goes back to the server.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BugReportOutbox {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int MAX_ENTRIES = 20;
    static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;
    static final long BASE_DELAY_MS = 60_000L;
    static final long MAX_DELAY_MS = 15 * 60_000L;
    static final int FLUSH_INTERVAL_TICKS = 20 * 60;
    /** A relay that is up but keeps refusing the upload (too big, bad request) can't fill days with retries. */
    static final int MAX_ATTEMPTS = 96;

    private static final String FILE_NAME = "bug-report-outbox.json";
    static final String KEY_SAVED = "chat.dungeontrain.bug_report.queued";
    static final String KEY_SENT = "chat.dungeontrain.bug_report.queued_sent";

    /**
     * One waiting report. {@code archiveDir} is relative to the game dir; {@code devRequestFull} is
     * non-null when the upload answered a developer log request (and says whether it was the full set).
     */
    record Entry(String id, UUID playerUuid, String playerName, String optionLabel, String systemInfo,
                 String archiveDir, long createdAtMs, int attempts, long nextAttemptMs,
                 @Nullable Boolean devRequestFull) {

        Entry afterFailedAttempt(long now) {
            return new Entry(id, playerUuid, playerName, optionLabel, systemInfo, archiveDir,
                    createdAtMs, attempts + 1, now + backoffMs(attempts), devRequestFull);
        }

        boolean expired(long now) {
            return now - createdAtMs > MAX_AGE_MS;
        }
    }

    /** Immutable snapshot, replaced on every change. Guarded by the class monitor. */
    private static List<Entry> entries = List.of();
    private static boolean loaded;
    /** Ids whose upload is running, so a flush never sends one twice at once. Guarded by the class monitor. */
    private static final Set<String> IN_FLIGHT = new HashSet<>();
    /**
     * Ids in {@link #IN_FLIGHT} handed to the server to post that the server has not started yet. A stopped
     * server never runs them, so only these are released at stop; an upload already on HTTP finishes
     * (or fails) through {@link #finish} by itself, and releasing it early would post it twice.
     */
    private static final Set<String> HANDED = new HashSet<>();
    /** Reads a due report's log folder, off the server thread. */
    private static final Executor READER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "DungeonTrain-BugReportOutbox");
        t.setDaemon(true);
        return t;
    });

    private BugReportOutbox() {}

    // ── Pure helpers (package-private for tests) ─────────────────────────

    /** Delay after the failed try that was number {@code attempts} (from 0): 1, 2, 4, 8 then 15 minutes. */
    static long backoffMs(int attempts) {
        int shift = Math.max(0, Math.min(attempts, 4));
        return Math.min(BASE_DELAY_MS << shift, MAX_DELAY_MS);
    }

    /** {@code list} plus {@code added}, keeping only the newest {@link #MAX_ENTRIES}. */
    static List<Entry> append(List<Entry> list, Entry added) {
        List<Entry> out = new ArrayList<>(list);
        out.add(added);
        while (out.size() > MAX_ENTRIES) {
            Entry dropped = out.remove(0);
            LOGGER.warn("[DungeonTrain] bug-report outbox full; dropping the oldest report ({})", dropped.id());
        }
        return List.copyOf(out);
    }

    /** {@code list} with the entry of {@code id} replaced by {@code replacement}, or removed when it is null. */
    static List<Entry> replace(List<Entry> list, String id, @Nullable Entry replacement) {
        List<Entry> out = new ArrayList<>(list.size());
        for (Entry e : list) {
            if (!e.id().equals(id)) {
                out.add(e);
            } else if (replacement != null) {
                out.add(replacement);
            }
        }
        return List.copyOf(out);
    }

    /** The oldest entry whose owner is online, not expired, and due at {@code now} (callers skip in-flight ones). */
    static Optional<Entry> nextDue(List<Entry> list, Predicate<UUID> online, long now) {
        return list.stream()
                .filter(e -> online.test(e.playerUuid()) && !e.expired(now) && now >= e.nextAttemptMs())
                .findFirst();
    }

    /**
     * The entry to start sending now, or empty: nothing while another upload runs, nothing at all while
     * the internet may not be used (so no log folder is read for a report that can't go anywhere).
     */
    static Optional<Entry> pickForSend(List<Entry> list, Set<String> inFlight, Predicate<UUID> online, long now,
                                       boolean networkAllowed) {
        if (!inFlight.isEmpty() || !networkAllowed) return Optional.empty();
        return nextDue(list, online, now);
    }

    /** Expired entries whose owner is online (so the drop can still be reported to them). */
    static List<Entry> expiredOnline(List<Entry> list, Predicate<UUID> online, long now) {
        return list.stream().filter(e -> e.expired(now) && online.test(e.playerUuid())).toList();
    }

    static String toJson(List<Entry> list) {
        JsonArray arr = new JsonArray();
        for (Entry e : list) {
            JsonObject o = new JsonObject();
            o.addProperty("id", e.id());
            o.addProperty("player", e.playerUuid().toString());
            o.addProperty("name", e.playerName());
            o.addProperty("label", e.optionLabel());
            o.addProperty("spec", e.systemInfo());
            o.addProperty("dir", e.archiveDir());
            o.addProperty("created", e.createdAtMs());
            o.addProperty("attempts", e.attempts());
            o.addProperty("next", e.nextAttemptMs());
            if (e.devRequestFull() != null) o.addProperty("devFull", e.devRequestFull());
            arr.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("pending", arr);
        return root.toString();
    }

    /** Parse an outbox file; a corrupt file or entry is skipped, never thrown. */
    static List<Entry> fromJson(String json) {
        List<Entry> out = new ArrayList<>();
        try {
            JsonArray arr = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("pending");
            if (arr == null) return List.of();
            for (JsonElement el : arr) {
                try {
                    JsonObject o = el.getAsJsonObject();
                    out.add(new Entry(o.get("id").getAsString(), UUID.fromString(o.get("player").getAsString()),
                            o.get("name").getAsString(), o.get("label").getAsString(),
                            o.has("spec") ? o.get("spec").getAsString() : "", o.get("dir").getAsString(),
                            o.get("created").getAsLong(), o.get("attempts").getAsInt(), o.get("next").getAsLong(),
                            o.has("devFull") ? o.get("devFull").getAsBoolean() : null));
                } catch (RuntimeException bad) {
                    LOGGER.warn("[DungeonTrain] bug-report outbox: skipping unreadable entry: {}", bad.toString());
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] bug-report outbox unreadable, starting empty: {}", e.toString());
            return List.of();
        }
        return List.copyOf(out);
    }

    /**
     * Resolve a stored archive folder under {@code <gameDir>/logs}, or null if it would point anywhere
     * else (the path comes back off disk).
     */
    @Nullable
    static Path resolveArchive(Path gameDir, String relative) {
        Path logsRoot = gameDir.resolve("logs").normalize();
        Path dir = gameDir.resolve(relative).normalize();
        return dir.startsWith(logsRoot) && !dir.equals(logsRoot) ? dir : null;
    }

    // ── Queue ────────────────────────────────────────────────────────────

    /**
     * Write a report to the outbox <i>before</i> its first upload, marked in flight, so leaving the world
     * (or quitting) while the upload is still timing out can't lose it. The caller posts it and hands
     * the result to {@link #finish}. {@code archiveDir} is the folder {@link BugReportLogStore#archive}
     * wrote. {@code reportId} ({@link BugReportId}) becomes the entry's id, so a resend posts the same
     * id. Returns null when it can't be kept (then the report is simply posted once, as before).
     */
    @Nullable
    public static synchronized Entry enqueueInFlight(ServerPlayer player, String reportId, String optionLabel,
                                                     String systemInfo, Path archiveDir,
                                                     @Nullable Boolean devRequestFull) {
        ensureLoaded();
        String rel;
        try {
            rel = gameDir().relativize(archiveDir.toAbsolutePath().normalize()).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[DungeonTrain] bug-report outbox: archive {} is outside the game dir", archiveDir);
            return null;
        }
        long now = System.currentTimeMillis();
        Entry e = new Entry(reportId, player.getUUID(), player.getGameProfile().getName(),
                optionLabel == null ? "Other" : optionLabel, systemInfo == null ? "" : systemInfo, rel,
                now, 0, now, devRequestFull);
        entries = append(entries, e);
        IN_FLIGHT.add(e.id());
        save();
        return e;
    }

    /**
     * An upload of {@code e} finished. Bookkeeping happens right here on the completing thread (so it
     * still lands if the server has stopped meanwhile); only chat and developer pings go through the
     * server. {@code firstTry} is the report's original upload, whose success needs no extra word.
     */
    public static void finish(MinecraftServer server, Entry e, boolean ok, boolean firstTry) {
        Entry next = null;
        boolean dropped = false;
        synchronized (BugReportOutbox.class) {
            IN_FLIGHT.remove(e.id());
            if (ok) {
                entries = replace(entries, e.id(), null);
            } else {
                next = e.afterFailedAttempt(System.currentTimeMillis());
                dropped = next.attempts() > MAX_ATTEMPTS;
                entries = replace(entries, e.id(), dropped ? null : next);
            }
            save();
        }
        if (ok && !firstTry) {
            LOGGER.info("[DungeonTrain] saved bug report from {} sent after {} attempt(s)", e.playerName(), e.attempts() + 1);
        } else if (dropped) {
            LOGGER.warn("[DungeonTrain] saved bug report from {} still refused after {} attempts; dropped",
                    e.playerName(), MAX_ATTEMPTS);
        } else if (!ok) {
            LOGGER.info("[DungeonTrain] bug report from {} could not be posted; next try in {} s",
                    e.playerName(), (next.nextAttemptMs() - System.currentTimeMillis() + 999) / 1000);
        }
        if (ok && firstTry) return;
        boolean sent = ok;
        boolean lost = dropped;
        server.execute(() -> {
            ServerPlayer player = server.getPlayerList().getPlayer(e.playerUuid());
            if (player == null) return;
            if (sent) {
                player.sendSystemMessage(Component.translatable(KEY_SENT).withStyle(ChatFormatting.GRAY));
                if (e.devRequestFull() != null) LogRequestManager.pingDeveloper(player, e.devRequestFull());
            } else if (lost) {
                if (e.devRequestFull() != null) LogRequestManager.pingDeveloperQueuedUploadFailed(player);
            } else if (firstTry) {
                player.sendSystemMessage(Component.translatable(KEY_SAVED).withStyle(ChatFormatting.GRAY));
            }
        });
    }

    // ── Flush ────────────────────────────────────────────────────────────

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % FLUSH_INTERVAL_TICKS != 0) return;
        flush(event.getServer());
    }

    @SubscribeEvent
    public static void onLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            flush(sp.server);
        }
    }

    /** Reports still being written get a moment to reach the disk and this outbox before the server goes. */
    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        BugReportSink.awaitArchives();
    }

    /** A stopped server never runs what was handed to it: let the next world's outbox send those again. */
    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        synchronized (BugReportOutbox.class) {
            Set<String> left = releaseOnStop(IN_FLIGHT, HANDED);
            IN_FLIGHT.retainAll(left);
            HANDED.clear();
        }
    }

    /** What stays in flight after a stop: everything except what was handed to the server and never run. */
    static Set<String> releaseOnStop(Set<String> inFlight, Set<String> handed) {
        Set<String> left = new HashSet<>(inFlight);
        left.removeAll(handed);
        return Set.copyOf(left);
    }

    /** Tests only: set what is in flight and what was handed to the server. */
    static synchronized void setInFlightForTests(Set<String> inFlight, Set<String> handed) {
        IN_FLIGHT.clear();
        IN_FLIGHT.addAll(inFlight);
        HANDED.clear();
        HANDED.addAll(handed);
    }

    /** Tests only. */
    static synchronized Set<String> inFlightForTests() {
        return Set.copyOf(IN_FLIGHT);
    }

    private static synchronized void flush(MinecraftServer server) {
        ensureLoaded();
        // One upload at a time, so every waiting report doesn't hit a relay that has only just come back.
        if (!IN_FLIGHT.isEmpty() || entries.isEmpty()) return;
        long now = System.currentTimeMillis();
        Predicate<UUID> online = uuid -> server.getPlayerList().getPlayer(uuid) != null;
        boolean changed = false;

        for (Entry e : expiredOnline(entries, online, now)) {
            entries = replace(entries, e.id(), null);
            changed = true;
            LOGGER.warn("[DungeonTrain] bug report from {} never reached the server in time; dropped", e.playerName());
            if (e.devRequestFull() != null) {
                ServerPlayer p = server.getPlayerList().getPlayer(e.playerUuid());
                if (p != null) LogRequestManager.pingDeveloperQueuedUploadFailed(p);
            }
        }

        // Internet access withdrawn: wait, don't read the logs or burn tries.
        Optional<Entry> due = pickForSend(entries, IN_FLIGHT, online, now, BugReportSink.networkAllowed(server));
        if (due.isEmpty()) {
            if (changed) save();
            return;
        }
        Entry e = due.get();
        Path dir = resolveArchive(gameDir(), e.archiveDir());
        IN_FLIGHT.add(e.id());
        save();
        CompletableFuture.supplyAsync(() -> dir == null ? List.<LogBlob>of() : readBlobs(dir), READER)
                .whenComplete((blobs, err) -> afterRead(server, e, dir, err == null ? blobs : List.of()));
    }

    /** On the reader thread: drop a report whose logs are gone, else hand the post to the server. */
    private static void afterRead(MinecraftServer server, Entry e, @Nullable Path dir, List<LogBlob> blobs) {
        if (blobs.isEmpty()) {
            synchronized (BugReportOutbox.class) {
                IN_FLIGHT.remove(e.id());
                entries = replace(entries, e.id(), null);
                save();
            }
            LOGGER.warn("[DungeonTrain] bug-report outbox: logs for {} are gone; dropping it", e.id());
            return;
        }
        if (!handOver(!server.isRunning() || server.isStopped(), e.id())) return;
        server.execute(() -> post(server, e, dir, blobs));
    }

    /**
     * Mark {@code id} as handed to the server to post; false when the server is {@code stopping}, and then it
     * waits here for the next one. Decided under the lock: a stopping server is no longer running (halt), or is
     * marked stopped (also after a crash) before ServerStoppedEvent, whose handler takes the same lock. So an
     * id handed over here is always released by that handler if the server never runs it.
     */
    static synchronized boolean handOver(boolean stopping, String id) {
        if (stopping) {
            IN_FLIGHT.remove(id);
            return false;
        }
        HANDED.add(id);
        return true;
    }

    /** The server is posting {@code id} now: from here its upload finishes or fails by itself. */
    static synchronized void started(String id) {
        HANDED.remove(id);
    }

    /** On the server thread: post it, unless its owner has left meanwhile (then it waits, no try counted). */
    private static void post(MinecraftServer server, Entry e, Path dir, List<LogBlob> blobs) {
        started(e.id());
        ServerPlayer player = server.getPlayerList().getPlayer(e.playerUuid());
        if (player == null || !games.brennan.dungeontrain.event.UploadConsent.allowed(player)) {
            synchronized (BugReportOutbox.class) {
                IN_FLIGHT.remove(e.id());
            }
            return;
        }
        CompletableFuture<Boolean> posted;
        try {
            posted = BugReportSink.post(player, BugReportId.isValid(e.id()) ? e.id() : null,
                    e.optionLabel(), e.systemInfo(), blobs,
                    BugReportLogStore.displayPath(dir));
        } catch (Throwable t) {
            posted = CompletableFuture.completedFuture(false);
        }
        posted.whenComplete((ok, err) -> finish(server, e, Boolean.TRUE.equals(ok), false));
    }

    private static List<LogBlob> readBlobs(Path dir) {
        if (!Files.isDirectory(dir)) return List.of();
        List<LogBlob> out = new ArrayList<>();
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.sorted().toList()) {
                String name = f.getFileName().toString();
                if (!Files.isRegularFile(f) || name.endsWith(".tmp")) continue;
                out.add(new LogBlob(name, Files.readAllBytes(f)));
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] bug-report outbox: could not read {}: {}", dir, e.getMessage());
            return List.of();
        }
        return List.copyOf(out);
    }

    // ── Persistence ──────────────────────────────────────────────────────

    private static Path gameDir() {
        return FMLPaths.GAMEDIR.get().toAbsolutePath().normalize();
    }

    private static Path file() {
        return gameDir().resolve("logs").resolve(FILE_NAME);
    }

    private static void ensureLoaded() {
        if (loaded) return;
        loaded = true;
        Path f = file();
        if (!Files.exists(f)) return;
        try {
            entries = fromJson(Files.readString(f, StandardCharsets.UTF_8));
            if (!entries.isEmpty()) {
                LOGGER.info("[DungeonTrain] {} saved bug report(s) waiting to be sent", entries.size());
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] bug-report outbox: could not read {}: {}", f, e.getMessage());
        }
    }

    private static void save() {
        Path f = file();
        try {
            if (entries.isEmpty()) {
                Files.deleteIfExists(f);
                return;
            }
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(FILE_NAME + ".tmp");
            Files.writeString(tmp, toJson(entries), StandardCharsets.UTF_8);
            try {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicFail) {
                Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] bug-report outbox: could not write {}: {}", f, e.getMessage());
        }
    }
}
