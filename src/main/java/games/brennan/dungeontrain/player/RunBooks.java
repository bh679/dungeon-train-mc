package games.brennan.dungeontrain.player;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What one run remembers about the books it has met, so they do not come round again too soon: which
 * community books the player was given and when, and which books they have seen the name of on a
 * chiseled bookshelf. Saved with {@link PlayerRunState}, and cleared with it on death.
 */
public final class RunBooks {

    private static final Codec<Integer> ID_KEY = Codec.STRING.comapFlatMap(RunBooks::parseId, String::valueOf);

    static final Codec<RunBooks> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        Codec.unboundedMap(ID_KEY, Codec.INT).optionalFieldOf("servedAt", Map.of()).forGetter(b -> b.servedAt),
        Codec.INT.listOf().optionalFieldOf("named", List.of()).forGetter(b -> List.copyOf(b.named)),
        Codec.STRING.listOf().optionalFieldOf("namedBuiltIn", List.of()).forGetter(b -> List.copyOf(b.namedBuiltIn))
    ).apply(instance, RunBooks::new));

    /** Community book id to when it was given, in real-time seconds. */
    private final Map<Integer, Integer> servedAt;
    /** Community books whose name was shown on a shelf. */
    private final Set<Integer> named;
    /** The mod's own books whose name was shown on a shelf, as {@code basename#variant}. */
    private final Set<String> namedBuiltIn;

    RunBooks() {
        this(Map.of(), List.of(), List.of());
    }

    private RunBooks(Map<Integer, Integer> servedAt, List<Integer> named, List<String> namedBuiltIn) {
        this.servedAt = new HashMap<>(servedAt);
        this.named = new HashSet<>(named);
        this.namedBuiltIn = new HashSet<>(namedBuiltIn);
    }

    private static DataResult<Integer> parseId(String key) {
        try {
            return DataResult.success(Integer.parseInt(key));
        } catch (NumberFormatException e) {
            return DataResult.error(() -> "Not a book id: " + key);
        }
    }

    void markServed(int bookId, int atSeconds) {
        servedAt.put(bookId, atSeconds);
    }

    boolean wasServed(int bookId) {
        return servedAt.containsKey(bookId);
    }

    Integer servedAtSeconds(int bookId) {
        return servedAt.get(bookId);
    }

    Set<Integer> servedIds() {
        return Collections.unmodifiableSet(servedAt.keySet());
    }

    /** Record that the player saw community book {@code bookId}'s name. Returns whether that was new. */
    public boolean markNamed(int bookId) {
        return named.add(bookId);
    }

    /** Whether the player saw community book {@code bookId}'s name on a shelf this run. */
    public boolean isNamed(int bookId) {
        return named.contains(bookId);
    }

    public Set<Integer> namedIds() {
        return Collections.unmodifiableSet(named);
    }

    /** {@link #markNamed(int)} for one of the mod's own books. */
    public boolean markNamed(String basename, int variantIndex) {
        return namedBuiltIn.add(key(basename, variantIndex));
    }

    /** {@link #isNamed(int)} for one of the mod's own books. */
    public boolean isNamed(String basename, int variantIndex) {
        return namedBuiltIn.contains(key(basename, variantIndex));
    }

    private static String key(String basename, int variantIndex) {
        return basename + "#" + variantIndex;
    }

    void copyFrom(RunBooks other) {
        clear();
        servedAt.putAll(other.servedAt);
        named.addAll(other.named);
        namedBuiltIn.addAll(other.namedBuiltIn);
    }

    void clear() {
        servedAt.clear();
        named.clear();
        namedBuiltIn.clear();
    }
}
