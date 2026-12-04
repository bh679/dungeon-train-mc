package games.brennan.dungeontrain.market;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * This world's market ledger: a random world id and a counter that rises on every market call. The
 * relay keeps the highest counter it has seen per world and closes a world whose counter fails to
 * rise, which is what an older copy of the world (a backup, or a copied save that fell behind) looks
 * like. "Markets don't work for backup worlds."
 *
 * <p>Written straight to {@code <world>/data/dungeontrain_market_ledger.json}, fsynced, on every bump,
 * not through SavedData: SavedData waits for the autosave, so a crash would roll the counter back and
 * a perfectly good world would read as a backup. A file inside the world folder still rolls back
 * with the folder, which is exactly the case to catch.</p>
 *
 * <p><b>Bound to the inventories.</b> The ledger alone is one file a backup restore could keep newer,
 * or delete. So it also remembers, per player, the last save sequence {@link MarketSave} stamped into
 * that player's own file ({@link MarketPlayerData#seq}), written AFTER the player file: a crash between
 * the two leaves the player ahead, which passes. A player file behind its ledger entry (restored from a
 * backup while the ledger was kept) or stamped by another world closes the market for that player
 * ({@link #admits}). A missing ledger in a world that has run the market before ({@link MarketWorldMark})
 * closes the world instead of starting over.</p>
 *
 * <p>Thread-safe: bumped from {@link MarketClient}'s request thread, stamped from the server thread.</p>
 */
public final class MarketLedger {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String FILE = "dungeontrain_market_ledger.json";

    /** Why a player may or may not trade here. */
    public enum Admission { OPEN, WORLD_CLOSED, PLAYER_CLOSED }

    private final Path file;
    private final String worldId;
    private long counter;
    private boolean closed;
    private final Map<UUID, Long> players;
    private final Set<UUID> closedPlayers;
    /** Sequences handed out this session (a save may fail before it is recorded). */
    private final Map<UUID, Long> issued = new HashMap<>();

    private MarketLedger(Path file, String worldId, long counter, boolean closed,
                         Map<UUID, Long> players, Set<UUID> closedPlayers) {
        this.file = file;
        this.worldId = worldId;
        this.counter = counter;
        this.closed = closed;
        this.players = new HashMap<>(players);
        this.closedPlayers = new HashSet<>(closedPlayers);
    }

    /** {@link #load(Path, String)} for a world with no mark yet. */
    public static MarketLedger load(Path dataDir) {
        return load(dataDir, null);
    }

    /**
     * Load (or create) the ledger in {@code dataDir}. {@code markedWorldId}: the id this world's
     * {@link MarketWorldMark} holds, null when it has none (a world that never ran the market). A file
     * that can't be read, a missing file in a marked world, or a file from another world makes a closed
     * ledger.
     */
    public static MarketLedger load(Path dataDir, @Nullable String markedWorldId) {
        Path file = dataDir.resolve(FILE);
        if (!Files.exists(file)) {
            if (markedWorldId != null) {
                // This world has traded before, and its ledger is gone: never start over (that is how a
                // restored backup would get a clean slate).
                LOGGER.warn("[DungeonTrain] Market ledger missing in a world that has used the market: market closed in this world");
                MarketLedger gone = new MarketLedger(file, markedWorldId, Long.MAX_VALUE, true, Map.of(), Set.of());
                gone.persist();
                return gone;
            }
            MarketLedger fresh = new MarketLedger(file, newWorldId(), 0, false, Map.of(), Set.of());
            fresh.persist();
            return fresh;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String id = o.get("worldId").getAsString();
            if (!id.matches("[0-9a-f]{32}")) throw new IOException("bad world id");
            Map<UUID, Long> players = new HashMap<>();
            if (o.has("players")) {
                for (Map.Entry<String, JsonElement> e : o.getAsJsonObject("players").entrySet()) {
                    players.put(UUID.fromString(e.getKey()), e.getValue().getAsLong());
                }
            }
            Set<UUID> closedPlayers = new HashSet<>();
            if (o.has("closedPlayers")) {
                for (JsonElement e : o.getAsJsonArray("closedPlayers")) closedPlayers.add(UUID.fromString(e.getAsString()));
            }
            boolean closed = o.has("closed") && o.get("closed").getAsBoolean();
            if (markedWorldId != null && !markedWorldId.equals(id)) {
                LOGGER.warn("[DungeonTrain] Market ledger belongs to another world: market closed in this world");
                closed = true;
            }
            return new MarketLedger(file, id, o.get("counter").getAsLong(), closed, players, closedPlayers);
        } catch (IOException | RuntimeException e) {
            // Never mint a fresh id over an unreadable ledger: that would let a tampered world start over.
            LOGGER.warn("[DungeonTrain] Market ledger unreadable ({}): market closed in this world", e.toString());
            return new MarketLedger(file, "0".repeat(32), Long.MAX_VALUE, true, Map.of(), Set.of());
        }
    }

    public String worldId() {
        return worldId;
    }

    public synchronized long counter() {
        return counter;
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    /** The next counter for one request, saved before it is used. -1 when the ledger can't be saved. */
    public synchronized long next() {
        if (closed) return -1;
        counter++;
        return persist() ? counter : -1;
    }

    /** The relay said this world is a backup (or its copy): close the market here for good. */
    public synchronized void markClosed() {
        closed = true;
        persist();
    }

    // ---- binding to the player files -------------------------------------------------------------

    /**
     * May this player trade here, given the stamp their own saved file carries? A player never stamped
     * by this world and unknown to the ledger is new here: open. Closing a player is recorded for good.
     */
    public synchronized Admission admits(UUID player, String stampedWorld, long stampedSeq) {
        if (closed) return Admission.WORLD_CLOSED;
        if (closedPlayers.contains(player)) return Admission.PLAYER_CLOSED;
        boolean otherWorld = stampedWorld != null && !stampedWorld.isEmpty() && !stampedWorld.equals(worldId);
        long recorded = players.getOrDefault(player, 0L);
        if (otherWorld || stampedSeq < recorded) {
            LOGGER.warn("[DungeonTrain] Market: {}'s saved inventory is older than this world's market ledger; market closed for them",
                player);
            closedPlayers.add(player);
            persist();
            return Admission.PLAYER_CLOSED;
        }
        return Admission.OPEN;
    }

    /** The sequence to stamp into this player's file at their next market save. */
    public synchronized long nextSeq(UUID player, long stampedSeq) {
        long base = Math.max(stampedSeq, Math.max(players.getOrDefault(player, 0L), issued.getOrDefault(player, 0L)));
        long next = base + 1;
        issued.put(player, next);
        return next;
    }

    /** The player's file now carries {@code seq} on disk: remember it (after the player save, never before). */
    public synchronized boolean record(UUID player, long seq) {
        if (seq <= players.getOrDefault(player, 0L)) return true;
        players.put(player, seq);
        return persist();
    }

    /** The sequence the ledger holds for {@code player} (0 = none). */
    public synchronized long recorded(UUID player) {
        return players.getOrDefault(player, 0L);
    }

    private boolean persist() {
        JsonObject o = new JsonObject();
        o.addProperty("worldId", worldId);
        o.addProperty("counter", counter);
        o.addProperty("closed", closed);
        JsonObject p = new JsonObject();
        players.forEach((k, v) -> p.addProperty(k.toString(), v));
        o.add("players", p);
        JsonArray c = new JsonArray();
        closedPlayers.forEach(u -> c.add(u.toString()));
        o.add("closedPlayers", c);
        try {
            Files.createDirectories(file.getParent());
            Path tmp = file.resolveSibling(FILE + ".tmp");
            Files.writeString(tmp, o.toString(), StandardCharsets.UTF_8);
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                ch.force(true);
            }
            Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            return true;
        } catch (IOException e) {
            LOGGER.warn("[DungeonTrain] Market ledger save failed: {}", e.toString());
            return false;
        }
    }

    private static String newWorldId() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
