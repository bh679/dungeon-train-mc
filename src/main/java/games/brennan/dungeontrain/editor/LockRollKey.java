package games.brennan.dungeontrain.editor;

import java.util.ArrayList;
import java.util.List;

/**
 * Lets two stamps share their <b>lock-group</b> rolls while every other roll stays their own.
 *
 * <p>A lock group rolls once per {@code (worldSeed, index, lockId)}, so the cells of one stamp agree.
 * A Half pair is two stamps of one carriage: the second half rolls at another carriage index on the
 * train, and at another seed in the editor's Test. Inside an open {@link Scope}, a lock roll whose
 * {@code (seed, index)} is mapped rolls at the mapped key instead, so the pair's groups land the same.
 * Position-keyed rolls (unlocked cells), loot, growth and every memo keep the real key.</p>
 *
 * <p>With no scope open every method returns its input, so nothing changes outside a pair.</p>
 */
public final class LockRollKey {

    private static final ThreadLocal<Scope> SCOPE = new ThreadLocal<>();

    private LockRollKey() {}

    /** Open a remap scope on this thread; close it with try-with-resources. Nests over any open one. */
    public static Scope open() {
        Scope scope = new Scope(SCOPE.get());
        SCOPE.set(scope);
        return scope;
    }

    /** The seed a lock roll at {@code (seed, index)} uses: the mapped one inside a scope, else {@code seed}. */
    public static long seed(int lockId, long seed, int index) {
        Mapping m = lockId > 0 ? find(seed, index) : null;
        return m == null ? seed : m.toSeed;
    }

    /** The index a lock roll at {@code (seed, index)} uses: the mapped one inside a scope, else {@code index}. */
    public static int index(int lockId, long seed, int index) {
        Mapping m = lockId > 0 ? find(seed, index) : null;
        return m == null ? index : m.toIndex;
    }

    /** True while a scope is open on this thread. */
    public static boolean isOpen() {
        return SCOPE.get() != null;
    }

    private static Mapping find(long seed, int index) {
        for (Scope s = SCOPE.get(); s != null; s = s.outer) {
            for (Mapping m : s.mappings) {
                if (m.fromSeed == seed && m.fromIndex == index) return m;
            }
        }
        return null;
    }

    private record Mapping(long fromSeed, int fromIndex, long toSeed, int toIndex) {}

    /** One open remap scope. */
    public static final class Scope implements AutoCloseable {
        private final Scope outer;
        private final List<Mapping> mappings = new ArrayList<>(2);

        private Scope(Scope outer) {
            this.outer = outer;
        }

        /** Lock rolls at {@code (fromSeed, fromIndex)} roll at {@code (toSeed, toIndex)}. */
        public Scope map(long fromSeed, int fromIndex, long toSeed, int toIndex) {
            if (fromSeed != toSeed || fromIndex != toIndex) {
                mappings.add(new Mapping(fromSeed, fromIndex, toSeed, toIndex));
            }
            return this;
        }

        @Override
        public void close() {
            if (SCOPE.get() == this) {
                if (outer == null) SCOPE.remove();
                else SCOPE.set(outer);
            }
        }
    }
}
