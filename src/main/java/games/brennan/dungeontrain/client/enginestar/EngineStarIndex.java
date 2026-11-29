package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Engine Stars loaded on this client, by block position (plot position for one on a carriage). Fed by
 * {@link games.brennan.dungeontrain.block.entity.EngineStarBlockEntity} as it loads and goes, read by the
 * renderer and the star picker. Free of client-only imports, so a stray server-side class load is harmless.
 */
public final class EngineStarIndex {

    private static final Set<BlockPos> STARS = ConcurrentHashMap.newKeySet();
    /** When each star loaded on this client ({@link net.minecraft.Util#getMillis}), for its rise out of the window. */
    private static final Map<BlockPos, Long> LOADED_AT = new ConcurrentHashMap<>();

    private EngineStarIndex() {}

    public static void add(BlockPos pos) {
        BlockPos at = pos.immutable();
        LOADED_AT.put(at, net.minecraft.Util.getMillis());
        STARS.add(at);
    }

    public static void remove(BlockPos pos) {
        STARS.remove(pos);
        LOADED_AT.remove(pos);
    }

    public static void clear() {
        STARS.clear();
        LOADED_AT.clear();
    }

    /** When the star at {@code pos} loaded on this client, or -1 when there is none. */
    public static long loadedAt(BlockPos pos) {
        return LOADED_AT.getOrDefault(pos, -1L);
    }

    public static boolean isEmpty() {
        return STARS.isEmpty();
    }

    /** A copy, safe to walk while stars load and go. */
    public static List<BlockPos> snapshot() {
        return List.copyOf(STARS);
    }
}
