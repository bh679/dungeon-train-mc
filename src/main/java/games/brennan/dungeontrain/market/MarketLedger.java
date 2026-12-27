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
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;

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
 * <p>Thread-safe: bumped from {@link MarketClient}'s request thread, stamped from the server thread.
 * State changes hold this object's lock only long enough to change memory and build a snapshot; the
 * disk write (with its fsync) happens outside it, under {@link #writeLock}, and never lets an older
 * snapshot replace a newer one.</p>
 *
 * <p><b>Off the tick.</b> {@link #record} (once per trade, on the server thread) hands its snapshot to a
 * background writer instead of fsyncing in place. That is safe because the guarantee the market needs
 * is "the ledger is on disk at a player's sequence before the relay hears of the trade", and every
 * relay call goes through {@link MarketClient#mutate}, whose {@link #next} writes the whole ledger
 * (players included) synchronously before the request leaves. {@link #next}, {@link #markClosed} and a
 * player closure in {@link #admits} stay synchronous.</p>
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
    /** Set when this world goes on from a nap's: a random id for this wake, and the counter it began at. */
    @Nullable
    private final String run;
    private final long base;
    /** The player napped and the counter went with them: no more are handed out here. */
    private boolean handedOver;
    /** Sequences handed out this session (a save may fail before it is recorded). */
    private final Map<UUID, Long> issued = new HashMap<>();

    /** Bumped (under this object's lock) on every change; the snapshot of each change carries it. */
    private long version;

    /** Serialises disk writes. Never taken while holding this object's lock, so a write never blocks a state read. */
    private final Object writeLock = new Object();
    /** Newest version whose write landed, and whether the newest attempted write succeeded. Under writeLock. */
    private long writtenVersion = -1;
    private long attemptedVersion = -1;
    private boolean lastWriteOk = true;
    /**
     * Set by {@link #close}: no write may land after it (a reopened world owns the file now). Volatile and
     * set without {@link #writeLock}, so a close never waits on a write stuck in the disk; a write checks it
     * again under {@link #MOVE_LOCK} just before its move.
     */
    private volatile boolean retired;
    /**
     * Held for a write's last {@code retired} check and its move, and by {@link #close} to set
     * {@code retired}: a write either lands before the close returns or never. Shared by every ledger in
     * the game, so a closed world's late write can't land over a reopened world's file. A move is a rename,
     * never an fsync; still, a close waits for it only {@link #MOVE_WAIT}, then retires anyway.
     */
    private static final ReentrantLock MOVE_LOCK = new ReentrantLock();
    private static final Duration MOVE_WAIT = Duration.ofSeconds(1);
    /** This ledger's own tmp file: a closed ledger's stuck write never mixes with the next one's. */
    private final Path tmp;
    /** Tests only: runs between a write's fsync and its move. */
    @Nullable
    volatile Runnable beforeMoveHook;
    /** Tests only: runs before a write's move, while it holds the move lock. */
    @Nullable
    volatile Runnable insideMoveHook;
    /** Tests only: runs before a write starts its tmp file. */
    @Nullable
    volatile Runnable beforeWriteHook;

    /** Newest snapshot waiting for the background writer (older ones are skipped). */
    private final AtomicReference<Snapshot> pending = new AtomicReference<>();
    private final Executor writer;
    @Nullable
    private final ExecutorService ownedWriter;

    private record Snapshot(long version, String json) {}

    /** A ledger file's content. */
    private record State(String worldId, long counter, boolean closed, Map<UUID, Long> players,
                         Set<UUID> closedPlayers, @Nullable String run, long base) {

        static State of(String worldId, long counter, boolean closed) {
            return new State(worldId, counter, closed, Map.of(), Set.of(), null, 0);
        }

        /** The start of a world that goes on from a nap's. */
        static State carriedOn(MarketHandOver.Carried carried) {
            MarketHandOver m = carried.market();
            String id = isWorldId(m.worldId()) ? m.worldId() : newWorldId();
            return new State(id, m.counter(), m.closed(), m.seq() > 0 ? Map.of(carried.player(), m.seq()) : Map.of(),
                m.playerClosed() ? Set.of(carried.player()) : Set.of(), newWorldId(), m.counter());
        }
    }

    private MarketLedger(Path file, State s, @Nullable Executor writer) {
        if (writer == null) {
            this.ownedWriter = Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(r, "DungeonTrain-MarketLedger");
                t.setDaemon(true);
                return t;
            });
            this.writer = ownedWriter;
        } else {
            this.ownedWriter = null;
            this.writer = writer;
        }
        this.file = file;
        this.tmp = file.resolveSibling(FILE + "." + newWorldId().substring(0, 12) + ".tmp");
        this.worldId = s.worldId();
        this.counter = s.counter();
        this.closed = s.closed();
        this.players = new HashMap<>(s.players());
        this.closedPlayers = new HashSet<>(s.closedPlayers());
        this.run = s.run();
        this.base = s.base();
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
        return load(dataDir, markedWorldId, null, null);
    }

    /**
     * {@link #load(Path, String)} for a world a nap wakes in: with no ledger yet, it goes on from the one the
     * nap {@code carried}. A ledger already here (the nap woke in this world before) is kept as it is.
     */
    public static MarketLedger load(Path dataDir, @Nullable String markedWorldId, @Nullable MarketHandOver.Carried carried) {
        return load(dataDir, markedWorldId, carried, null);
    }

    /** {@link #load(Path, String)} with the background writer given (tests run it inline or by hand). */
    static MarketLedger load(Path dataDir, @Nullable String markedWorldId, @Nullable Executor writer) {
        return load(dataDir, markedWorldId, null, writer);
    }

    private static MarketLedger load(Path dataDir, @Nullable String markedWorldId,
                                     @Nullable MarketHandOver.Carried carried, @Nullable Executor writer) {
        Path file = dataDir.resolve(FILE);
        if (!Files.exists(file)) {
            if (markedWorldId != null) {
                // This world has traded before, and its ledger is gone: never start over (that is how a
                // restored backup would get a clean slate).
                LOGGER.warn("[DungeonTrain] Market ledger missing in a world that has used the market: market closed in this world");
                MarketLedger gone = new MarketLedger(file, State.of(markedWorldId, Long.MAX_VALUE, true), writer);
                gone.persistNow();
                return gone;
            }
            State start = carried == null ? State.of(newWorldId(), 0, false) : State.carriedOn(carried);
            MarketLedger fresh = new MarketLedger(file, start, writer);
            fresh.persistNow();
            return fresh;
        }
        try {
            return new MarketLedger(file, readState(file, markedWorldId), writer);
        } catch (IOException | RuntimeException e) {
            // Never mint a fresh id over an unreadable ledger: that would let a tampered world start over.
            LOGGER.warn("[DungeonTrain] Market ledger unreadable ({}): market closed in this world", e.toString());
            return new MarketLedger(file, State.of("0".repeat(32), Long.MAX_VALUE, true), writer);
        }
    }

    static boolean isWorldId(String id) {
        return id != null && id.matches("[0-9a-f]{32}");
    }

    /** What the ledger in {@code file}, of a world that isn't running, hands over for {@code player}. Changes nothing. */
    static MarketHandOver readHandOver(Path file, String markedWorldId, UUID player) {
        try {
            State s = readState(file, markedWorldId.isEmpty() ? null : markedWorldId);
            return new MarketHandOver(s.worldId(), s.counter(), s.closed(), s.closedPlayers().contains(player),
                s.players().getOrDefault(player, 0L));
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Market ledger unreadable ({}): market stays closed for the nap", e.toString());
            return MarketHandOver.SHUT;
        }
    }

    /** Read a ledger file; closed when the world is marked as another. Throws when it isn't a whole ledger. */
    private static State readState(Path file, @Nullable String markedWorldId) throws IOException {
        JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        String id = o.get("worldId").getAsString();
        if (!isWorldId(id)) throw new IOException("bad world id");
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
        String run = o.has("run") ? o.get("run").getAsString() : null;
        return new State(id, o.get("counter").getAsLong(), closed, players, closedPlayers, run,
            run == null ? 0L : o.get("base").getAsLong());
    }

    /** Tests only. */
    Path tmpFile() {
        return tmp;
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

    /** This wake's id, or null in a world that doesn't go on from a nap's. */
    @Nullable
    public String run() {
        return run;
    }

    /** The counter {@link #run} began at. */
    public long base() {
        return base;
    }

    /**
     * {@code player} naps: what this world's market record hands over, taken in one step with refusing every
     * later counter here. A call that already took its counter is at or below the one handed over; one that
     * hasn't gets no answer and stays waiting on the player ({@link MarketClient}).
     */
    public synchronized MarketHandOver handOver(UUID player) {
        handedOver = true;
        return new MarketHandOver(worldId, counter, closed, closedPlayers.contains(player), players.getOrDefault(player, 0L));
    }

    /** The nap wasn't saved after all: carry on here. */
    public synchronized void takeBack() {
        handedOver = false;
    }

    public synchronized boolean isHandedOver() {
        return handedOver;
    }

    /** The next counter for one request, saved before it is used. -1 when the ledger can't be saved, or was handed over. */
    public long next() {
        Snapshot snap;
        long mine;
        synchronized (this) {
            if (closed || handedOver) return -1;
            counter++;
            mine = counter;
            snap = snapshot();
        }
        return write(snap) ? mine : -1;
    }

    /** The relay said this world is a backup (or its copy): close the market here for good. */
    public void markClosed() {
        Snapshot snap;
        synchronized (this) {
            closed = true;
            snap = snapshot();
        }
        write(snap);
    }

    // ---- binding to the player files -------------------------------------------------------------

    /**
     * May this player trade here, given the stamp their own saved file carries? A player never stamped
     * by this world and unknown to the ledger is new here: open. Closing a player is recorded for good.
     */
    public Admission admits(UUID player, String stampedWorld, long stampedSeq) {
        Snapshot snap;
        synchronized (this) {
            if (closed) return Admission.WORLD_CLOSED;
            if (closedPlayers.contains(player)) return Admission.PLAYER_CLOSED;
            boolean otherWorld = stampedWorld != null && !stampedWorld.isEmpty() && !stampedWorld.equals(worldId);
            long recorded = players.getOrDefault(player, 0L);
            if (!otherWorld && stampedSeq >= recorded) return Admission.OPEN;
            LOGGER.warn("[DungeonTrain] Market: {}'s saved inventory is older than this world's market ledger; market closed for them",
                player);
            closedPlayers.add(player);
            snap = snapshot();
        }
        // Rare, and a closure must stick: written before the answer goes back.
        write(snap);
        return Admission.PLAYER_CLOSED;
    }

    /** The sequence to stamp into this player's file at their next market save. */
    public synchronized long nextSeq(UUID player, long stampedSeq) {
        long base = Math.max(stampedSeq, Math.max(players.getOrDefault(player, 0L), issued.getOrDefault(player, 0L)));
        long next = base + 1;
        issued.put(player, next);
        return next;
    }

    /**
     * The player's file now carries {@code seq} on disk: remember it (after the player save, never before).
     * The write happens in the background; the next {@link #next} (which every relay call makes first)
     * writes it synchronously if the background writer has not got there yet.
     */
    public void record(UUID player, long seq) {
        Snapshot snap;
        synchronized (this) {
            if (seq <= players.getOrDefault(player, 0L)) return;
            players.put(player, seq);
            snap = snapshot();
        }
        pending.accumulateAndGet(snap, (old, neu) -> old == null || neu.version() > old.version() ? neu : old);
        try {
            writer.execute(this::writePending);
        } catch (RuntimeException e) {
            // Writer gone (closed): write here rather than lose it.
            writePending();
        }
    }

    /** Write whatever the background writer has waiting, on this thread. Tests and {@link #close}. */
    void flush() {
        writePending();
        synchronized (writeLock) {
            // wait out a write the background writer may have in progress
        }
    }

    /**
     * Write anything waiting, stop the background writer (waiting up to {@code timeout} for a write in
     * progress), and refuse every later write: a world reopened in this game now owns the file.
     */
    public void close(Duration timeout) {
        CountDownLatch done = new CountDownLatch(1);
        try {
            writer.execute(() -> {
                writePending();
                done.countDown();
            });
            if (!done.await(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                LOGGER.warn("[DungeonTrain] Market ledger: last write still running after {} ms; dropped", timeout.toMillis());
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            writePending();
        }
        retire(MOVE_WAIT);
        if (ownedWriter != null) ownedWriter.shutdown();
    }

    /** Refuse every later write, waiting at most {@code wait} for a move in progress to finish first. */
    private void retire(Duration wait) {
        boolean locked = false;
        try {
            locked = MOVE_LOCK.tryLock(wait.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            retired = true;
        } finally {
            if (locked) MOVE_LOCK.unlock();
        }
        if (!locked) LOGGER.warn("[DungeonTrain] Market ledger: a save was still moving into place at close");
    }

    /** The sequence the ledger holds for {@code player} (0 = none). */
    public synchronized long recorded(UUID player) {
        return players.getOrDefault(player, 0L);
    }

    private void writePending() {
        Snapshot snap = pending.getAndSet(null);
        if (snap != null) write(snap);
    }

    /** Write the current state now, on this thread (load only). */
    private void persistNow() {
        Snapshot snap;
        synchronized (this) {
            snap = snapshot();
        }
        write(snap);
    }

    /** The current state as JSON, tagged with a new version. Caller holds this object's lock. */
    private Snapshot snapshot() {
        version++;
        JsonObject o = new JsonObject();
        o.addProperty("worldId", worldId);
        o.addProperty("counter", counter);
        o.addProperty("closed", closed);
        if (run != null) {
            o.addProperty("run", run);
            o.addProperty("base", base);
        }
        JsonObject p = new JsonObject();
        players.forEach((k, v) -> p.addProperty(k.toString(), v));
        o.add("players", p);
        JsonArray c = new JsonArray();
        closedPlayers.forEach(u -> c.add(u.toString()));
        o.add("closedPlayers", c);
        return new Snapshot(version, o.toString());
    }

    /**
     * Put {@code snap} on disk unless a newer one is already there. True when the disk now holds this
     * snapshot or a newer one; false when the newest write attempted so far failed (a caller whose state
     * rode in a newer snapshot that failed must fail too) or the ledger was closed.
     */
    private boolean write(Snapshot snap) {
        synchronized (writeLock) {
            if (retired) return false;
            if (snap.version() <= attemptedVersion) return lastWriteOk && writtenVersion >= snap.version();
            attemptedVersion = snap.version();
            lastWriteOk = writeFile(snap.json());
            if (lastWriteOk) writtenVersion = snap.version();
            return lastWriteOk;
        }
    }

    private boolean writeFile(String json) {
        try {
            Files.createDirectories(file.getParent());
            Runnable before = beforeWriteHook;
            if (before != null) before.run();
            Files.writeString(tmp, json, StandardCharsets.UTF_8);
            try (FileChannel ch = FileChannel.open(tmp, StandardOpenOption.WRITE)) {
                ch.force(true);
            }
            Runnable hook = beforeMoveHook;
            if (hook != null) hook.run();
            boolean moved = false;
            MOVE_LOCK.lock();
            try {
                Runnable inside = insideMoveHook;
                if (inside != null) inside.run();
                if (!retired) {
                    Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                    moved = true;
                }
            } finally {
                MOVE_LOCK.unlock();
            }
            // Closed while this write was on the disk: leave the file to the new owner.
            if (!moved) Files.deleteIfExists(tmp);
            return moved;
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
