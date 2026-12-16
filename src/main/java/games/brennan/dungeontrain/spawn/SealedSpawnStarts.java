package games.brennan.dungeontrain.spawn;

import games.brennan.dungeontrain.portal.PortalTwinSpace;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.function.IntPredicate;

/**
 * Ends a natural-spawn try that starts in sealed twin space (the basement under the bedrock, or the
 * attic over the upside-down band's lid) before it does any work.
 *
 * <p><b>Why so many start there.</b> The spawner draws a try's height evenly between the build floor
 * and the surface. Solid rock ends a try at once, which is where most of them end in a vanilla world.
 * The basement is 80 blocks of air, so a try there runs its whole loop, looking up biomes and spawn
 * lists for a mob with nothing to stand on. Measured on three overworld rides (2026-12-16): 74% of
 * tries started there and made about 85% of the spawn-list lookups.</p>
 *
 * <p><b>The same mobs spawn.</b> {@code BasementSpawnGuard} refuses every natural spawn in this space
 * by the same test, so a try that stays in it can add nothing. A try keeps its height but drifts
 * sideways, and twin space depends on X (a sunk stretch has real ground at basement height), so a try
 * is ended only when the space is sealed {@link #DRIFT} blocks either side as well.</p>
 */
public final class SealedSpawnStarts {

    /** {@code /dungeontrain debug sealedspawns <on|off>}: off lets the tries run, to compare. */
    public static volatile boolean ENABLED = true;

    /** Furthest a try is taken to drift in X: up to 5 blocks per pack member, packs of up to nine or so. */
    static final int DRIFT = 48;

    private SealedSpawnStarts() {}

    /** Whether a try starting at {@code pos} can only ever reach sealed space. */
    public static boolean isSealed(ServerLevel level, BlockPos pos) {
        if (!level.dimension().equals(Level.OVERWORLD)) return false;
        int y = pos.getY();
        return sealedAcross(pos.getX(), x -> PortalTwinSpace.isInside(level, x, y));
    }

    /** Pure: sealed at {@code x} and at both ends of the drift. */
    static boolean sealedAcross(int x, IntPredicate sealedAt) {
        return sealedAt.test(x) && sealedAt.test(x - DRIFT) && sealedAt.test(x + DRIFT);
    }
}
