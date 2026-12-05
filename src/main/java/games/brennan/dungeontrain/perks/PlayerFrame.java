package games.brennan.dungeontrain.perks;

import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.joml.Vector3d;

import javax.annotation.Nullable;

/**
 * Which frame a cosmic carpet or Engine Star goes in: the train carriage the player is on (so it rides
 * with the train), or the world when they are off it. Only Dungeon Train carriages count. Sable's tracking alone is not enough: it can drop a
 * player still standing on the deck (a teleport, a respawn) and hold one who has just stepped off. So a
 * carriage counts only when it has its own blocks under the player's feet.
 */
public final class PlayerFrame {

    private PlayerFrame() {}

    /** How far under the feet a floor still counts: a jump, or the drop off a ledge the carpet settles down. */
    static final int REACH = ConstellationWindowPlacement.SETTLE + 1;

    /** The answer {@link #choose} picks. */
    enum Choice { TRACKING, OTHER, WORLD }

    /** The carriage the player is on, or null for the world. */
    @Nullable
    public static SubLevel of(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        SubLevel tracking = Sable.HELPER.getTrackingSubLevel(player);
        if (tracking != null && !isTrain(tracking)) tracking = null;
        boolean trackingFloor = tracking != null && hasFloor(tracking, player);
        SubLevel other = trackingFloor ? null : otherWithFloor(level, player, tracking);
        Choice c = choose(tracking != null, trackingFloor, other != null,
            !trackingFloor && other == null && worldHasFloor(level, player));
        return switch (c) {
            case TRACKING -> tracking;
            case OTHER -> other;
            case WORLD -> null;
        };
    }

    /**
     * The carriage with a floor under the player wins, Sable's first; else the world when it has one;
     * else (mid-air beside a moving train) whatever Sable says.
     */
    static Choice choose(boolean tracking, boolean trackingFloor, boolean otherFloor, boolean worldFloor) {
        if (tracking && trackingFloor) return Choice.TRACKING;
        if (otherFloor) return Choice.OTHER;
        if (worldFloor || !tracking) return Choice.WORLD;
        return Choice.TRACKING;
    }

    /** Another carriage whose bounds reach under the feet and that has its own floor there. */
    @Nullable
    private static SubLevel otherWithFloor(ServerLevel level, ServerPlayer player, @Nullable SubLevel skip) {
        BoundingBox3d probe = new BoundingBox3d(
            player.getX() - 0.5, player.getY() - REACH - 1, player.getZ() - 0.5,
            player.getX() + 0.5, player.getY() + 1.0, player.getZ() + 0.5);
        for (SubLevel sub : Sable.HELPER.getAllIntersecting(level, probe)) {
            if (sub == skip || !isTrain(sub)) continue;
            if (hasFloor(sub, player)) return sub;
        }
        return null;
    }

    /** A live Dungeon Train carriage group, not some other Sable body (a ragdoll, loose debris). */
    private static boolean isTrain(SubLevel sub) {
        return !sub.isRemoved() && sub instanceof ServerSubLevel server && SableManagedShip.isDungeonTrainManaged(server);
    }

    /** A block of the carriage's own at the feet or within {@link #REACH} under them. */
    private static boolean hasFloor(SubLevel sub, ServerPlayer player) {
        LevelPlot plot = sub.getPlot();
        if (plot == null) return false;
        Vector3d local = sub.logicalPose().transformPositionInverse(
            new Vector3d(player.getX(), player.getY() + 0.01, player.getZ()));
        BlockPos feet = BlockPos.containing(local.x, local.y, local.z);
        for (int d = 0; d <= REACH; d++) {
            if (!CarriageDeck.blockInPlot(plot, feet.below(d)).isAir()) return true;
        }
        return false;
    }

    /** A world block at the feet or within {@link #REACH} under them. */
    private static boolean worldHasFloor(ServerLevel level, ServerPlayer player) {
        BlockPos feet = player.blockPosition();
        for (int d = 0; d <= REACH; d++) {
            if (!level.getBlockState(feet.below(d)).isAir()) return true;
        }
        return false;
    }
}
