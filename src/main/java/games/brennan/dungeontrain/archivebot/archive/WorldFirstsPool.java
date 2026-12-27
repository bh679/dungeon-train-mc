package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.relay.WorldFirstsClient;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The relay's record books as last read, for the world firsts boards. Both lists are fetched together,
 * at most once per {@link #TTL_MS} and once per {@link #RETRY_MS} after a failure; until the first
 * answer lands there are no boards to show. Thread-safe: the lists are swapped whole.
 */
public final class WorldFirstsPool {

    static final long TTL_MS = 300_000L;
    static final long RETRY_MS = 30_000L;

    private static volatile List<WorldFirsts.First> firsts;
    private static volatile List<WorldFirsts.ItemFirst> items;
    private static volatile long fetchedAt;
    private static volatile long attemptedAt;
    private static final AtomicBoolean IN_FLIGHT = new AtomicBoolean(false);

    /** Every find of an item, and what happened to its number 1. */
    static final ItemReads<WorldFirsts.ItemFind> FINDS = new ItemReads<>(WorldFirstsClient::itemFinds, WorldFirsts::parseFinds);
    static final ItemReads<WorldFirsts.ItemStep> HISTORY = new ItemReads<>(WorldFirstsClient::itemHistory, WorldFirsts::parseHistory);

    private WorldFirstsPool() {}

    /** The advancement record book, once it has been read. */
    public static Optional<List<WorldFirsts.First>> firsts() {
        return Optional.ofNullable(firsts);
    }

    /** Whether the number 1 vault finds have been read: before that, "nobody found it" is not known. */
    public static boolean itemsRead() {
        return items != null;
    }

    /** The number 1 vault finds; empty until read, or from a relay that does not list them yet. */
    public static List<WorldFirsts.ItemFirst> items() {
        List<WorldFirsts.ItemFirst> now = items;
        return now == null ? List.of() : now;
    }

    /** Whether a fetch is due at {@code now}, given when the last good one and the last try were. */
    static boolean due(long now, long fetchedAt, long attemptedAt) {
        if (fetchedAt > 0 && now - fetchedAt < TTL_MS) return false;
        return attemptedAt == 0 || now - attemptedAt >= RETRY_MS;
    }

    /** Read both books again when due. Cheap to call often; never blocks. */
    public static void refresh() {
        if (!DungeonTrainConfig.isWorldInfoToRelay()) return;
        long now = System.currentTimeMillis();
        if (!due(now, fetchedAt, attemptedAt) || !IN_FLIGHT.compareAndSet(false, true)) return;
        attemptedAt = now;
        WorldFirstsClient.advancementFirsts(body -> {
            try {
                if (body != null) {
                    WorldFirsts.parseFirsts(body).ifPresent(list -> {
                        firsts = list;
                        fetchedAt = System.currentTimeMillis();
                    });
                }
            } finally {
                IN_FLIGHT.set(false);
            }
        });
        WorldFirstsClient.itemFirsts(body -> {
            if (body != null) WorldFirsts.parseItems(body).ifPresent(list -> items = list);
        });
    }
}
