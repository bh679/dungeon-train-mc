package games.brennan.dungeontrain.client.enginestar;

import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Engine Stars loaded on this client, by block position (plot position for one on a carriage). Fed by
 * {@link games.brennan.dungeontrain.block.entity.EngineStarBlockEntity} as it loads and goes, read by the
 * renderer and the star picker. Free of client-only imports, so a stray server-side class load is harmless.
 */
public final class EngineStarIndex {

    private static final Set<BlockPos> STARS = ConcurrentHashMap.newKeySet();

    private EngineStarIndex() {}

    public static void add(BlockPos pos) {
        STARS.add(pos.immutable());
    }

    public static void remove(BlockPos pos) {
        STARS.remove(pos);
    }

    public static void clear() {
        STARS.clear();
    }

    public static boolean isEmpty() {
        return STARS.isEmpty();
    }

    /** A copy, safe to walk while stars load and go. */
    public static List<BlockPos> snapshot() {
        return List.copyOf(STARS);
    }
}
