package games.brennan.dungeontrain.compat.photo;

import games.brennan.dungeontrain.block.entity.PhotographFrameBlockEntity;
import games.brennan.dungeontrain.portal.PortalCorridorMask;
import games.brennan.dungeontrain.ship.PlotWorldPositions;
import games.brennan.dungeontrain.train.CarriageContentsPlacer;
import games.brennan.dungeontrain.train.CarriageTestSession;
import games.brennan.dungeontrain.train.ContentsFlip;
import games.brennan.dungeontrain.train.ContentsFlip.Flip;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import com.mojang.logging.LogUtils;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;

/**
 * A {@code dungeontrain:random_playerphoto} hung in a photo frame in a template becomes a community
 * photo each time the template is stamped on the train, drawn from the same pool as the chest roll in
 * {@code ContainerContentsRoller} ({@link SharedPhotos#hangFound}). A frame shows its photo without
 * spending it: the photo leaves the pool when a player opens it, so frames never drain the pool.
 *
 * <p>{@link #resolveIn} runs after a contents stamp, beside the player-head pass. Editor plots are
 * stamped with {@link CarriageContentsPlacer#EDITOR_SENTINEL_PIDX} and keep the placeholder, so an
 * author still sees which frames will take a photo.</p>
 *
 * <p>The pool is empty for the first moments of a server and whenever the relay is off. A frame
 * stamped then is left empty and marked pending, and {@link #tickPending} fills it once there is
 * a photo to hang — the flag only ever comes from a stamp, so editor frames never resolve on their own.</p>
 *
 * <p>The editor's Test the Carriage stamps through here too ({@link CarriageTestSession#isTestStamp}).
 * There it previews a pool photo without handing it out — a test re-stamps on every reroll — and
 * with an empty pool it hangs {@link TestFramePhoto} rather than waiting.</p>
 */
public final class RandomFramePhotos {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** Salt keeping this roll independent of every other deterministic roll on the same cell. */
    private static final long SALT_FRAME_PHOTO = 0xF4A3E9407051DEL;

    private static final long MIX_X = 0x9E3779B97F4A7C15L;
    private static final long MIX_Y = 0xBF58476D1CE4E5B9L;
    private static final long MIX_Z = 0x94D049BB133111EBL;
    private static final long MIX_C = 0xCAFEBABE12345678L;

    /** How often a pending frame asks the pool again. */
    private static final int PENDING_RETRY_TICKS = 40;

    private RandomFramePhotos() {}

    /** Swap every random-photo placeholder hung in the stamped box for a community photo. */
    public static void resolveIn(ServerLevel level, BlockPos origin, Vec3i size, long seed, int carriageIndex,
                                 PortalCorridorMask mask, Flip flip) {
        if (carriageIndex == CarriageContentsPlacer.EDITOR_SENTINEL_PIDX) return;
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        boolean test = CarriageTestSession.isTestStamp(carriageIndex);
        List<String> seen = new ArrayList<>();
        int placeholders = 0;
        int pending = 0;
        for (int x = 0; x < size.getX(); x++) {
            for (int y = 0; y < size.getY(); y++) {
                for (int z = 0; z < size.getZ(); z++) {
                    BlockPos localPos = new BlockPos(x, y, z);
                    BlockPos worldPos = origin.offset(localPos);
                    if (mask.covers(worldPos)) continue;
                    if (!(level.getBlockEntity(worldPos) instanceof PhotographFrameBlockEntity frame)) continue;
                    if (test) seen.add(localPos.toShortString() + " " + frame.getBlockState()
                        .getValue(games.brennan.dungeontrain.block.PhotographFrameBlock.FACING) + " s" + frame.size());
                    if (!frame.hasRandomPlaceholder()) continue;
                    placeholders++;
                    // mapLocal is its own inverse: the authored cell, so the pick follows the frame.
                    BlockPos authored = ContentsFlip.mapLocal(localPos, size, flip);
                    long cellSeed = seedFor(seed, carriageIndex, authored);
                    ItemStack found = test ? SharedPhotos.previewFound(cellSeed)
                        : SharedPhotos.hangFound(cellSeed, nearestPlayer(level, origin, size));
                    if (found.isEmpty() && test) found = TestFramePhoto.create(level.registryAccess());
                    if (found.isEmpty()) {
                        frame.markPendingRandomPhoto();
                        pending++;
                    } else {
                        frame.setPhoto(found);
                    }
                }
            }
        }
        if (placeholders > 0 && !test) {
            LOGGER.debug("[DungeonTrain] carriage frames pIdx={}: {} placeholders, {} photos, {} pending",
                carriageIndex, placeholders, placeholders - pending, pending);
        }
        if (test) {
            LOGGER.debug("[DungeonTrain] test frames: flip={} masters(local, facing, size)={}",
                ContentsFlip.label(flip), seen);
        }
    }

    /**
     * {@link #resolveIn} for a dimensional room's own blocks: the frames its template hung, not a
     * contents stamp's.
     *
     * <p>Walks the block entities of the chunks the box overlaps rather than every cell, because a
     * room is tiled into many copies and each copy stamps through here. {@code spend} is true only
     * for the arrival room, which hangs photos as a carriage does ({@link SharedPhotos#hangFound}); the
     * copies re-stamp as the tiling window slides, so they show a plain pool pick
     * ({@link SharedPhotos#pickFound}) instead.</p>
     *
     * <p>Only placeholders are touched, so a restored copy keeps the photos it already shows. No flip:
     * rooms are stamped as authored.</p>
     */
    public static void resolveInRoom(ServerLevel level, BlockPos origin, Vec3i size, long seed, int pairKey,
                                     PortalCorridorMask mask, boolean spend) {
        if (size.getX() <= 0 || size.getY() <= 0 || size.getZ() <= 0) return;
        List<PhotographFrameBlockEntity> frames = placeholderFramesIn(level, origin, size, mask);
        if (frames.isEmpty()) return;
        ServerPlayer near = spend ? nearestPlayer(level, origin, size) : null;
        int pending = 0;
        for (PhotographFrameBlockEntity frame : frames) {
            BlockPos local = frame.getBlockPos().subtract(origin);
            long cellSeed = seedFor(seed, pairKey, local);
            ItemStack found = spend ? SharedPhotos.hangFound(cellSeed, near) : SharedPhotos.pickFound(cellSeed);
            if (found.isEmpty()) {
                frame.markPendingRandomPhoto();
                pending++;
            } else {
                frame.setPhoto(found);
            }
        }
        LOGGER.debug("[DungeonTrain] room frames at {} pair={} spend={}: {} placeholders, {} photos, {} pending",
            origin, pairKey, spend, frames.size(), frames.size() - pending, pending);
    }

    /** Placeholder frames standing in the box, outside {@code mask}, from the loaded chunks' block entities. */
    private static List<PhotographFrameBlockEntity> placeholderFramesIn(ServerLevel level, BlockPos origin,
                                                                        Vec3i size, PortalCorridorMask mask) {
        BlockPos max = origin.offset(size.getX() - 1, size.getY() - 1, size.getZ() - 1);
        List<PhotographFrameBlockEntity> out = new ArrayList<>();
        for (int cx = origin.getX() >> 4; cx <= max.getX() >> 4; cx++) {
            for (int cz = origin.getZ() >> 4; cz <= max.getZ() >> 4; cz++) {
                net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (net.minecraft.world.level.block.entity.BlockEntity be : chunk.getBlockEntities().values()) {
                    if (!(be instanceof PhotographFrameBlockEntity frame)) continue;
                    BlockPos pos = frame.getBlockPos();
                    if (!insideBox(pos, origin, max) || mask.covers(pos)) continue;
                    if (frame.hasRandomPlaceholder()) out.add(frame);
                }
            }
        }
        return out;
    }

    /** True when {@code pos} lies in the inclusive box {@code min}..{@code max}. Pure, for the test. */
    static boolean insideBox(BlockPos pos, BlockPos min, BlockPos max) {
        return pos.getX() >= min.getX() && pos.getX() <= max.getX()
            && pos.getY() >= min.getY() && pos.getY() <= max.getY()
            && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
    }

    /** Server ticker for every frame master; only a pending frame does any work. */
    public static void tickPending(Level level, BlockPos pos, BlockState state, PhotographFrameBlockEntity frame) {
        if (!frame.pendingRandomPhoto() || frame.hasPhoto()) return;
        if (Math.floorMod(level.getGameTime() + pos.hashCode(), PENDING_RETRY_TICKS) != 0) return;
        if (!(level instanceof ServerLevel server)) return;
        ItemStack found = SharedPhotos.hangFound(seedFor(level.getGameTime(), 0, pos),
            nearestPlayer(server, pos, Vec3i.ZERO));
        if (!found.isEmpty()) frame.setPhoto(found);
    }

    /**
     * The player nearest the stamped box's centre (Favourite Author: whose follows its frames draw for),
     * or null with nobody in the level. Measured from the carriage's world position
     * ({@link PlotWorldPositions}). No distance cap: carriages are stamped well ahead of the train, and
     * the nearest player is still the one riding toward them.
     */
    static ServerPlayer nearestPlayer(ServerLevel level, BlockPos origin, Vec3i size) {
        net.minecraft.world.phys.Vec3 c = PlotWorldPositions.worldPoint(level, origin,
            size.getX() / 2.0, size.getY() / 2.0, size.getZ() / 2.0);
        ServerPlayer best = null;
        double bestD = Double.MAX_VALUE;
        for (ServerPlayer p : level.players()) {
            if (p.isSpectator()) continue;
            double d = p.distanceToSqr(c.x, c.y, c.z);
            if (d < bestD) {
                bestD = d;
                best = p;
            }
        }
        return best;
    }

    /** Deterministic per-cell seed for the photo a frame draws. */
    static long seedFor(long seed, int carriageIndex, BlockPos cell) {
        long state = seed
            ^ ((long) cell.getX() * MIX_X)
            ^ ((long) cell.getY() * MIX_Y)
            ^ ((long) cell.getZ() * MIX_Z)
            ^ ((long) carriageIndex * MIX_C)
            ^ SALT_FRAME_PHOTO;
        state = (state ^ (state >>> 30)) * 0xBF58476D1CE4E5B9L;
        state = (state ^ (state >>> 27)) * 0x94D049BB133111EBL;
        return state ^ (state >>> 31);
    }
}
