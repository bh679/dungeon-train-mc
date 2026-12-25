package games.brennan.dungeontrain.mixin.vista;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import games.brennan.dungeontrain.compat.vista.LoadedRaySpan;
import net.mehvahdjukaar.vista.common.mob_gaze.GazeRedirect;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Keeps Vista's "is a player watching this through a TV" ray from loading or generating chunks on
 * the server.
 *
 * <p><b>Why:</b> with a camera within 64 blocks of an enderman, Vista casts a 64 block ray along
 * the view of every player within 64 blocks ({@code EndermanFreezeWhenLookedAtThroughTVGoal.canUse
 * → GazeRedirect.findWatcherThroughScreens → traceGazeTo → clip → Level.clip}). A vanilla ray reads
 * blocks with a loading {@code getChunk}, so a ray that left the loaded area made the server thread
 * generate chunks inline: a 47 s freeze 45 ticks into a new world in a player's /bug report.</p>
 *
 * <p><b>How:</b> every ray in {@code GazeRedirect} goes through its private static
 * {@code clip(Level, Player, Vec3 origin, Vec3 dir, double range)} (callers: the enderman goal, the
 * TV anger check, the player's look-through-TV hit test). This wraps it and shortens {@code range}
 * to the stretch that is already loaded ({@link LoadedRaySpan}, asked with
 * {@link ServerChunkCache#getChunkNow}, which never loads), so the ray ends in a miss at the edge of
 * the loaded area. A ray wholly inside loaded chunks, and every client ray, is passed on untouched.</p>
 *
 * <p>Bytecode-verified against {@code vista 1.21.1-5.5.7}. <b>Re-verify on any {@code vista_version}
 * bump</b>: {@code clip} must still be the only caller of {@code Level.clip} in {@code GazeRedirect},
 * with {@code end = origin + dir.scale(range)}.</p>
 */
@Mixin(value = GazeRedirect.class, remap = false)
public abstract class GazeRedirectNoSyncLoadMixin {

    @WrapMethod(method = "clip")
    private static BlockHitResult dungeontrain$clipLoadedOnly(final Level level, final Player player,
                                                              final Vec3 origin, final Vec3 dir,
                                                              final double range,
                                                              final Operation<BlockHitResult> original) {
        if (!(level instanceof ServerLevel serverLevel)) {
            return original.call(level, player, origin, dir, range);
        }
        final ServerChunkCache chunks = serverLevel.getChunkSource();
        final double loaded = LoadedRaySpan.loadedLength(origin.x, origin.z, dir.x, dir.z, range,
                key -> chunks.getChunkNow(ChunkPos.getX(key), ChunkPos.getZ(key)) != null);
        if (loaded >= range) {
            return original.call(level, player, origin, dir, range);
        }
        if (loaded <= 0.0) {
            return BlockHitResult.miss(origin, Direction.getNearest(dir.x, dir.y, dir.z).getOpposite(),
                    BlockPos.containing(origin));
        }
        return original.call(level, player, origin, dir, loaded);
    }
}
