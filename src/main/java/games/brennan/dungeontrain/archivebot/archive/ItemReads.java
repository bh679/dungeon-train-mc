package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.config.DungeonTrainConfig;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * One relay list per item, as last read: shown from here, and read again when {@link WorldFirstsPool#due}.
 * Thread-safe: a list is swapped whole.
 */
final class ItemReads<T> {

    private record Read<T>(List<T> list, long fetchedAt, long attemptedAt) {}

    private final Map<String, Read<T>> reads = new ConcurrentHashMap<>();
    private final Set<String> inFlight = ConcurrentHashMap.newKeySet();
    private final BiConsumer<String, Consumer<String>> ask;
    private final Function<String, Optional<List<T>>> parse;

    /** {@code ask} fetches one item's list and hands over the answer's body, or null when there was none. */
    ItemReads(BiConsumer<String, Consumer<String>> ask, Function<String, Optional<List<T>>> parse) {
        this.ask = ask;
        this.parse = parse;
    }

    /** {@code itemId}'s list as last read; empty until then. */
    List<T> get(String itemId) {
        Read<T> had = reads.get(itemId);
        return had == null ? List.of() : had.list();
    }

    /** Read {@code itemId}'s list again when due; {@code loaded} runs on the HTTP thread after a good answer. */
    void refresh(String itemId, Runnable loaded) {
        if (!DungeonTrainConfig.isWorldInfoToRelay()) return;
        long now = System.currentTimeMillis();
        Read<T> had = reads.getOrDefault(itemId, new Read<>(List.of(), 0, 0));
        if (!WorldFirstsPool.due(now, had.fetchedAt(), had.attemptedAt()) || !inFlight.add(itemId)) return;
        reads.put(itemId, new Read<>(had.list(), had.fetchedAt(), now));
        ask.accept(itemId, body -> {
            try {
                if (body == null) return;
                parse.apply(body).ifPresent(list -> {
                    reads.put(itemId, new Read<>(list, System.currentTimeMillis(), now));
                    loaded.run();
                });
            } finally {
                inFlight.remove(itemId);
            }
        });
    }
}
