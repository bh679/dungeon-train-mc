package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.train.CarriageDims;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.Objects;

/**
 * Where a live room's box stands in this world, and the half turn to the other world's view of it.
 *
 * <p>The Minecraft-facing side of {@link PortalLiveTurn}, which holds the maths. Room-local space
 * has its origin at the room box's minimum corner, so both worlds agree on it whatever their trains
 * and twin lanes are doing.</p>
 *
 * <h2>Who turns</h2>
 * <p>Each world sends its <b>own</b> room-local numbers ({@link #toLocal}) and the receiver turns
 * them ({@link #remoteToWorld}). Nothing is turned before it is sent, so neither side needs to know
 * which of the two it is.</p>
 *
 * <h2>Anchored on the room, not on the whole structure</h2>
 * <p>The hallways either side of the room are rolled per world (their look, their furnishing, long
 * or short) and are not the same after a half turn: both baffles stand on one side. So only the room
 * box is promised to match. A point in a hallway still converts, as a point before {@code x = 0} or
 * past the room's length, and lands in the other world's opposite hallway. When the two hallways are
 * the same length that is exactly the turn about the middle of the whole structure.</p>
 *
 * @param origin the room box's minimum corner in this world
 * @param turn   the half turn for a box of this room's length and width
 */
public record PortalLiveFrame(BlockPos origin, PortalLiveTurn turn) {

    public PortalLiveFrame {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(turn, "turn");
        origin = origin.immutable();
    }

    /** The frame of a room box at {@code roomOrigin}. */
    public static PortalLiveFrame of(BlockPos roomOrigin, Vec3i roomSize) {
        return new PortalLiveFrame(roomOrigin, new PortalLiveTurn(roomSize.getX(), roomSize.getZ()));
    }

    /** The frame of a stamped pair's room, read off the structure the way everything else reads it. */
    public static PortalLiveFrame of(PortalStructure structure, CarriageDims dims,
                                     PortalCarriageLayout layout) {
        return of(structure.roomOrigin(dims, layout), structure.roomSize());
    }

    /** A world position as room-local, the form that is sent to the other world. */
    public Vec3 toLocal(Vec3 world) {
        return new Vec3(world.x - origin.getX(), world.y - origin.getY(), world.z - origin.getZ());
    }

    /** A room-local position of this world's own, back in the world. */
    public Vec3 toWorld(Vec3 local) {
        return new Vec3(local.x + origin.getX(), local.y + origin.getY(), local.z + origin.getZ());
    }

    /** A world block position as a room-local cell, the form that is sent to the other world. */
    public BlockPos toLocalCell(BlockPos world) {
        return world.subtract(origin);
    }

    /** A room-local cell of this world's own, back in the world. */
    public BlockPos toWorldCell(BlockPos local) {
        return local.offset(origin);
    }

    /** Where a room-local position the <b>other</b> world sent is in this world. */
    public Vec3 remoteToWorld(Vec3 remoteLocal) {
        PortalLiveTurn.Point turned = turn.turn(remoteLocal.x, remoteLocal.y, remoteLocal.z);
        return toWorld(new Vec3(turned.x(), turned.y(), turned.z()));
    }

    /** Which block in this world a room-local cell the <b>other</b> world sent is. */
    public BlockPos remoteCellToWorld(BlockPos remoteLocal) {
        PortalLiveTurn.Cell turned =
            turn.turnCell(remoteLocal.getX(), remoteLocal.getY(), remoteLocal.getZ());
        return toWorldCell(new BlockPos(turned.x(), turned.y(), turned.z()));
    }

    /** A yaw the other world sent, as it reads here. Body yaw and head yaw alike. */
    public static float remoteYaw(float remoteYawDegrees) {
        return PortalLiveTurn.turnYaw(remoteYawDegrees);
    }

    /** A velocity or knockback the other world sent, as it points here. */
    public static Vec3 remoteVelocity(Vec3 remote) {
        PortalLiveTurn.Point turned = PortalLiveTurn.turnVelocity(remote.x, remote.y, remote.z);
        return new Vec3(turned.x(), turned.y(), turned.z());
    }

    /** A block state seen from the other world: the same block, turned half a circle. */
    public static BlockState turnState(BlockState state) {
        return state.rotate(Rotation.CLOCKWISE_180);
    }
}
