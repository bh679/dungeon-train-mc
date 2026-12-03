package games.brennan.dungeontrain.compat.photo;

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3dc;
import dev.ryanhcode.sable.sublevel.SubLevel;
import games.brennan.dungeontrain.compat.vista.TvBlocks;
import games.brennan.dungeontrain.compat.vista.TvGrid;
import games.brennan.dungeontrain.player.LiveStreamers;
import games.brennan.dungeontrain.player.ServerLiveStatus;
import net.mehvahdjukaar.vista.common.tv.TVBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import org.joml.Vector3d;

import java.util.Set;

/**
 * The Live Eye selfie with your own stream behind you ({@code enchiridion/watching_you}, "Feedback Loop").
 *
 * <p>Judged on the server when the photo lands ({@link PhotoAdvancementEvents}): a selfie, taken by this
 * server's streamer, with a switched-on TV tuned to their own channel behind them. "Behind" is the selfie's
 * background: within {@link #REACH} blocks of the camera, inside a {@link #HALF_ANGLE_DEG}-degree cone pointing
 * opposite the way the player faces, with nothing solid between the camera and a block of the screen.</p>
 *
 * <p>A TV on the train sits in its Sable plot, not at its world position, so every sub-level whose world box
 * comes near the camera is searched too, with the camera moved into that plot's own frame.</p>
 */
final class SelfieStreamTv {

    /** How far behind the player a TV still counts, in blocks. */
    static final double REACH = 16.0;
    /** Half the opening of the cone behind the player, in degrees. */
    static final double HALF_ANGLE_DEG = 50.0;
    private static final double COS_HALF_ANGLE = Math.cos(Math.toRadians(HALF_ANGLE_DEG));
    /** The widest screen Vista builds is a few blocks across: search this much past {@link #REACH} for its master. */
    private static final int SCREEN_MARGIN = 8;

    private SelfieStreamTv() {}

    /** Whether this shot earns the advancement. */
    static boolean earns(ServerPlayer player, boolean selfie) {
        if (!selfie) return false;
        if (!LiveStreamers.isStreamer(player.server, player.getUUID())) return false;
        boolean secondLive = ServerLiveStatus.isSecondStreamLive(player.server);
        boolean playerIsSecond = ServerLiveStatus.isSecondStreamer(player.server, player.getGameProfile().getName());
        Vec3 eye = player.getEyePosition();
        Vec3 behind = player.getLookAngle().scale(-1.0);
        ServerLevel level = player.serverLevel();
        if (anyTvBehind(level, eye, behind, secondLive, playerIsSecond)) return true;
        return anyTvBehindOnSubLevels(level, eye, behind, secondLive, playerIsSecond);
    }

    /** Search each sub-level near the camera, in its own plot frame. */
    private static boolean anyTvBehindOnSubLevels(ServerLevel level, Vec3 eye, Vec3 behind,
                                                  boolean secondLive, boolean playerIsSecond) {
        SubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) return false;
        for (SubLevel sub : container.getAllSubLevels()) {
            if (sub.isRemoved() || !near(sub.boundingBox(), eye)) continue;
            Pose3dc pose = sub.logicalPose();
            Vector3d plotEye = pose.transformPositionInverse(new Vector3d(eye.x, eye.y, eye.z));
            Vector3d plotAhead = pose.transformPositionInverse(
                new Vector3d(eye.x + behind.x, eye.y + behind.y, eye.z + behind.z));
            Vec3 e = new Vec3(plotEye.x, plotEye.y, plotEye.z);
            Vec3 d = new Vec3(plotAhead.x - plotEye.x, plotAhead.y - plotEye.y, plotAhead.z - plotEye.z);
            if (anyTvBehind(level, e, d, secondLive, playerIsSecond)) return true;
        }
        return false;
    }

    private static boolean near(BoundingBox3dc box, Vec3 p) {
        return p.x >= box.minX() - REACH && p.x <= box.maxX() + REACH
            && p.y >= box.minY() - REACH && p.y <= box.maxY() + REACH
            && p.z >= box.minZ() - REACH && p.z <= box.maxZ() + REACH;
    }

    /** Any qualifying screen around {@code eye}, in whichever frame {@code eye} and {@code behind} are given. */
    private static boolean anyTvBehind(ServerLevel level, Vec3 eye, Vec3 behind,
                                       boolean secondLive, boolean playerIsSecond) {
        int r = (int) Math.ceil(REACH) + SCREEN_MARGIN;
        int minCx = ((int) Math.floor(eye.x) - r) >> 4, maxCx = ((int) Math.floor(eye.x) + r) >> 4;
        int minCz = ((int) Math.floor(eye.z) - r) >> 4, maxCz = ((int) Math.floor(eye.z) + r) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (be instanceof TVBlockEntity tv
                        && be.getBlockPos().closerToCenterThan(eye, r)
                        && qualifies(level, tv, eye, behind, secondLive, playerIsSecond)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean qualifies(ServerLevel level, TVBlockEntity tv, Vec3 eye, Vec3 behind,
                                     boolean secondLive, boolean playerIsSecond) {
        BlockPos master = tv.getBlockPos();
        if (!TvGrid.isLitMaster(level, master)) return false;
        ItemStack cassette = tv.getItem(0);
        if (!TvBlocks.isLiveCassette(cassette)) return false;
        if (!showsStreamer(TvBlocks.isSecondCassette(cassette), secondLive, playerIsSecond)) return false;
        Set<BlockPos> screen = TvGrid.tiles(level, master);
        for (BlockPos tile : screen) {
            Vec3 centre = Vec3.atCenterOf(tile);
            if (inCone(eye, behind, centre) && visible(level, eye, centre, screen)) return true;
        }
        return false;
    }

    /**
     * Whether a TV tuned to the second stream ({@code secondCassette}) or the first shows this streamer.
     * With no second stream live, both cassettes show the first, which is the streamer's. Pure, for the tests.
     */
    static boolean showsStreamer(boolean secondCassette, boolean secondLive, boolean playerIsSecond) {
        return !secondLive || secondCassette == playerIsSecond;
    }

    /** Whether {@code target} is within {@link #REACH} of {@code eye} and inside the cone along {@code dir}. Pure. */
    static boolean inCone(Vec3 eye, Vec3 dir, Vec3 target) {
        Vec3 to = target.subtract(eye);
        double dist = to.length();
        if (dist > REACH || dist < 1.0e-6) return false;
        double dirLen = dir.length();
        if (dirLen < 1.0e-6) return false;
        return to.dot(dir) / (dist * dirLen) >= COS_HALF_ANGLE;
    }

    /** Nothing solid between the camera and the tile, other than the screen itself. */
    private static boolean visible(ServerLevel level, Vec3 eye, Vec3 centre, Set<BlockPos> screen) {
        BlockHitResult hit = level.clip(new ClipContext(eye, centre, ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, CollisionContext.empty()));
        return hit.getType() == HitResult.Type.MISS || screen.contains(hit.getBlockPos());
    }
}
