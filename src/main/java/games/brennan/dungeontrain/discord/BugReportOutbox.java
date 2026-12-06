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
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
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
 * the server, oldest first, with a growing delay between tries. A landed post tells the player in chat
 * (and pings the developer for a requested upload); an entry older than {@link #MAX_AGE_MS} or whose
 * folder is gone is dropped. Best-effort throughout: nothing here throws into game logic.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BugReportOutbox {

    private static final Logger LOGGER = LogUtils.getLogger();

    static final int MAX_ENTRIES = 20;
    static final long MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000;
    static final long BASE_DELAY_MS = 60_000L;
    static final long MAX_DELAY_MS = 15 * 60_000L;
    static final int FLUSH_INTERVAL_TICKS = 20 * 60;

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
            int next = attempts + 1;
            return new Entry(id, playerUuid, playerName, optionLabel, systemInfo, archiveDir,
                    createdAtMs, next, now + backoffMs(next), devRequestFull);
        }

        boolean expired(long now) {
            return now - createdAtMs > MAX_AGE_MS;
        }
    }

    /** Immutable snapshot, replaced on every change. Guarded by the class monitor. */
    private static List<Entry> entries = List.of();
    private static boolean loaded;
    private static boolean inFlight;

    private BugReportOutbox() {}

    // ── Pure helpers (package-private for tests) ─────────────────────────

    /** Delay before the next try after {@code attempts} failed resends: 1, 2, 4, 8 then 15 minutes. */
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

    /** The oldest entry whose owner is online, not expired, and due at {@code now}. */
    static Optional<Entry> nextDue(List<Entry> list, Predicate<UUID> online, long now) {
        return list.stream()
                .filter(e -> online.test(e.playerUuid()) && !e.expired(now) && now >= e.nextAttemptMs())
                .findFirst();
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
     * Keep a report whose upload failed, to resend once the relay answers again. {@code archiveDir} is
     * the folder {@link BugReportLogStore#archive} wrote. Returns whether it was queued.
     */
    public static synchronized boolean enqueue(ServerPlayer player, String optionLabel, String systemInfo,
                                               Path archiveDir, @Nullable Boolean devRequestFull) {
        ensureLoaded();
        String rel;
        try {
            rel = gameDir().relativize(archiveDir.toAbsolutePath().normalize()).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            LOGGER.warn("[DungeonTrain] bug-report outbox: archive {} is outside the game dir", archiveDir);
            return false;
        }
        long now = System.currentTimeMillis();
        Entry e = new Entry(UUID.randomUUID().toString(), player.getUUID(), player.getGameProfile().getName(),
                optionLabel == null ? "Other" : optionLabel, systemInfo == null ? "" : systemInfo, rel,
                now, 0, now + backoffMs(0), devRequestFull);
        entries = append(entries, e);
        save();
        LOGGER.info("[DungeonTrain] bug report from {} could not be posted; saved to resend ({} waiting)",
                e.playerName(), entries.size());
        return true;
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

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        synchronized (BugReportOutbox.class) {
            inFlight = false;
        }
    }

    private static synchronized void flush(MinecraftServer server) {
        ensureLoaded();
        if (inFlight || entries.isEmpty()) return;
        long now = System.currentTimeMillis();
        Predicate<UUID> online = uuid -> server.getPlayerList().getPlayer(uuid) != null;

        for (Entry e : expiredOnline(entries, online, now)) {
            entries = replace(entries, e.id(), null);
            LOGGER.warn("[DungeonTrain] bug report from {} never reached the server in time; dropped", e.playerName());
            if (e.devRequestFull() != null) {
                ServerPlayer p = server.getPlayerList().getPlayer(e.playerUuid());
                if (p != null) LogRequestManager.pingDeveloperQueuedUploadFailed(p);
            }
        }

        Optional<Entry> due = nextDue(entries, online, now);
        while (due.isPresent()) {
            Entry e = due.get();
            ServerPlayer player = server.getPlayerList().getPlayer(e.playerUuid());
            Path dir = resolveArchive(gameDir(), e.archiveDir());
            List<LogBlob> blobs = dir == null ? List.of() : readBlobs(dir);
            if (player == null || blobs.isEmpty()) {
                LOGGER.warn("[DungeonTrain] bug-report outbox: logs for {} are gone; dropping it", e.id());
                entries = replace(entries, e.id(), null);
                due = nextDue(entries, online, now);
                continue;
            }
            inFlight = true;
            save();
            send(server, player, e, dir, blobs);
            return;
        }
        save();
    }

    private static void send(MinecraftServer server, ServerPlayer player, Entry e, Path dir, List<LogBlob> blobs) {
        CompletableFuture<Boolean> posted;
        try {
            posted = BugReportSink.post(player, e.optionLabel(), e.systemInfo(), blobs,
                    BugReportLogStore.displayPath(dir));
        } catch (Throwable t) {
            posted = CompletableFuture.completedFuture(false);
        }
        posted.whenComplete((ok, err) -> server.execute(() -> onSent(server, e, Boolean.TRUE.equals(ok))));
    }

    private static synchronized void onSent(MinecraftServer server, Entry e, boolean ok) {
        inFlight = false;
        ServerPlayer player = server.getPlayerList().getPlayer(e.playerUuid());
        if (ok) {
            entries = replace(entries, e.id(), null);
            LOGGER.info("[DungeonTrain] saved bug report from {} sent after {} retr{}",
                    e.playerName(), e.attempts() + 1, e.attempts() == 0 ? "y" : "ies");
            if (player != null) {
                player.sendSystemMessage(Component.translatable(KEY_SENT).withStyle(ChatFormatting.GRAY));
                if (e.devRequestFull() != null) LogRequestManager.pingDeveloper(player, e.devRequestFull());
            }
        } else {
            Entry next = e.afterFailedAttempt(System.currentTimeMillis());
            entries = replace(entries, e.id(), next);
            LOGGER.info("[DungeonTrain] saved bug report from {} still can't be posted; next try in {} s",
                    e.playerName(), backoffMs(next.attempts()) / 1000);
        }
        save();
    }

    /** Tell the player their report is saved and will go once the server is reachable again. */
    static void notifySaved(ServerPlayer player) {
        player.sendSystemMessage(Component.translatable(KEY_SAVED).withStyle(ChatFormatting.GRAY));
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
