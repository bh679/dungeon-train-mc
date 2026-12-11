package games.brennan.dungeontrain.client.perks;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * An in-memory copy of every player's hidden classes ({@link ClassChoiceStore}'s file), so the Engine Star can
 * read the choice each frame without touching the disk. The file is read at most once until {@link #clear()};
 * a {@link #put} replaces the copy at once, so a save shows on the next frame. Thread-safe: {@link #peek} never
 * blocks or reads, the rest serialise on this object.
 */
final class ClassChoiceCache {

    /** What {@link #peek} sees: not read yet, or read (with or without an entry for that player). */
    record Peek(boolean loaded, Optional<Set<String>> hidden) {
        static final Peek NOT_LOADED = new Peek(false, Optional.empty());
    }

    private final Supplier<Map<String, Set<String>>> loader;
    private volatile Map<String, Set<String>> all;

    ClassChoiceCache(Supplier<Map<String, Set<String>>> loader) {
        this.loader = loader;
    }

    /** Never reads the file. */
    Peek peek(String player) {
        Map<String, Set<String>> snap = all;
        return snap == null ? Peek.NOT_LOADED : new Peek(true, Optional.ofNullable(snap.get(player)));
    }

    /** Reads the file only if it hasn't been read yet. */
    synchronized Optional<Set<String>> get(String player) {
        return Optional.ofNullable(loaded().get(player));
    }

    /** Reads the file if it hasn't been read; a copy already set (by a put, say) is kept. */
    synchronized void prime() {
        loaded();
    }

    /** Sets one player's choice and returns the whole new copy, for writing to disk. */
    synchronized Map<String, Set<String>> put(String player, Set<String> hidden) {
        Map<String, Set<String>> next = new HashMap<>(loaded());
        next.put(player, Set.copyOf(hidden));
        all = Map.copyOf(next);
        return all;
    }

    synchronized void clear() {
        all = null;
    }

    private Map<String, Set<String>> loaded() {
        Map<String, Set<String>> snap = all;
        if (snap == null) {
            snap = Map.copyOf(loader.get());
            all = snap;
        }
        return snap;
    }
}
