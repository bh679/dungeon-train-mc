package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.HexFormat;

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
 * <p>Not thread-safe on its own; {@link MarketClient} bumps it from its single request thread.</p>
 */
public final class MarketLedger {

    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String FILE = "dungeontrain_market_ledger.json";

    private final Path file;
    private String worldId;
    private long counter;
    private boolean closed;

    private MarketLedger(Path file, String worldId, long counter, boolean closed) {
        this.file = file;
        this.worldId = worldId;
        this.counter = counter;
        this.closed = closed;
    }

    /** Load (or create) the ledger in {@code dataDir}. A file that can't be read makes a closed ledger. */
    public static MarketLedger load(Path dataDir) {
        Path file = dataDir.resolve(FILE);
        if (!Files.exists(file)) {
            MarketLedger fresh = new MarketLedger(file, newWorldId(), 0, false);
            fresh.persist();
            return fresh;
        }
        try {
            JsonObject o = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            String id = o.get("worldId").getAsString();
            if (!id.matches("[0-9a-f]{32}")) throw new IOException("bad world id");
            return new MarketLedger(file, id, o.get("counter").getAsLong(), o.has("closed") && o.get("closed").getAsBoolean());
        } catch (IOException | RuntimeException e) {
            // Never mint a fresh id over an unreadable ledger: that would let a tampered world start over.
            LOGGER.warn("[DungeonTrain] Market ledger unreadable ({}): market closed in this world", e.toString());
            return new MarketLedger(file, "0".repeat(32), Long.MAX_VALUE, true);
        }
    }

    public String worldId() {
        return worldId;
    }

    public long counter() {
        return counter;
    }

    public boolean isClosed() {
        return closed;
    }

    /** The next counter for one request, saved before it is used. -1 when the ledger can't be saved. */
    public long next() {
        if (closed) return -1;
        counter++;
        return persist() ? counter : -1;
    }

    /** The relay said this world is a backup (or its copy): close the market here for good. */
    public void markClosed() {
        closed = true;
        persist();
    }

    private boolean persist() {
        JsonObject o = new JsonObject();
        o.addProperty("worldId", worldId);
        o.addProperty("counter", counter);
        o.addProperty("closed", closed);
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
