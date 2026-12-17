package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.data.SavedDataFile;
import net.minecraft.nbt.CompoundTag;

import javax.annotation.Nullable;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * A world's market record as a nap carries it into the world it wakes in, which then goes on as the same
 * market world ({@link MarketLedger#load(Path, String, Carried)}): the same id and counter, so trades
 * still waiting settle, deliveries still arrive, and an older copy is still told apart.
 *
 * @param worldId      the market world's id; empty when it couldn't be read
 * @param counter      the last counter it handed out
 * @param closed       the market is closed in that world
 * @param playerClosed the market is closed there for the player who naps
 * @param seq          that player's save sequence as the ledger holds it
 */
public record MarketHandOver(String worldId, long counter, boolean closed, boolean playerClosed, long seq) {

    /** Closed, whatever the record said: it is missing, unreadable, or can't be trusted. */
    public static final MarketHandOver SHUT = new MarketHandOver("", 0L, true, true, 0L);

    private static final String TAG_WORLD = "worldId";
    private static final String TAG_COUNTER = "counter";
    private static final String TAG_CLOSED = "closed";
    private static final String TAG_PLAYER_CLOSED = "playerClosed";
    private static final String TAG_SEQ = "seq";
    private static final String DATA_DIR = "data";

    /** A hand-over and the player it belongs to. */
    public record Carried(UUID player, MarketHandOver market) {}

    public CompoundTag toTag() {
        CompoundTag t = new CompoundTag();
        t.putString(TAG_WORLD, worldId);
        t.putLong(TAG_COUNTER, counter);
        t.putBoolean(TAG_CLOSED, closed);
        t.putBoolean(TAG_PLAYER_CLOSED, playerClosed);
        t.putLong(TAG_SEQ, seq);
        return t;
    }

    /** {@link #SHUT} when {@code t} is not a whole record. */
    public static MarketHandOver fromTag(CompoundTag t) {
        String id = t.getString(TAG_WORLD);
        if (!MarketLedger.isWorldId(id) || !t.contains(TAG_COUNTER) || !t.contains(TAG_SEQ) || t.getLong(TAG_COUNTER) < 0) {
            return SHUT;
        }
        return new MarketHandOver(id, t.getLong(TAG_COUNTER), t.getBoolean(TAG_CLOSED),
            t.getBoolean(TAG_PLAYER_CLOSED), t.getLong(TAG_SEQ));
    }

    /**
     * The record of a world that isn't running, read from its save folder without changing it. Null when that
     * world never ran the market; {@link #SHUT} when it did and its record is missing or unreadable.
     */
    @Nullable
    public static MarketHandOver read(Path levelDir, UUID player) {
        SavedDataFile.Result mark = SavedDataFile.read(levelDir, MarketWorldMark.NAME);
        if (mark.unreadable()) return SHUT;
        String markedId = mark.data().getString(TAG_WORLD);
        Path file = levelDir.resolve(DATA_DIR).resolve(MarketLedger.FILE);
        if (!Files.exists(file)) return markedId.isEmpty() ? null : SHUT;
        return MarketLedger.readHandOver(file, markedId, player);
    }
}
