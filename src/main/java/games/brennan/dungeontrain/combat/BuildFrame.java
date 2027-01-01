package games.brennan.dungeontrain.combat;

import games.brennan.dungeontrain.ship.CarriageDeck;
import games.brennan.dungeontrain.ship.ManagedShip;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import games.brennan.dungeontrain.train.NearbyCarriages;
import games.brennan.dungeontrain.train.PlayerPlacedTrainBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;

import java.util.List;

/**
 * Where a building mob's blocks go: the plot of the carriage it stands on, so they travel with the train, or the
 * world when {@code ship} is null. Cells and points are in that frame unless a name says world.
 */
record BuildFrame(ServerLevel level, SableManagedShip ship) {

    /** Padding around a carriage's box when looking for the carriages next to a point. */
    private static final double CARRIAGE_PAD = 2.0;
    private static final double FOOT_INSET = 1.0e-3;
    /** Lifts the feet off the block line before finding their cell: a moving carriage jitters the height. */
    static final double FEET_PROBE = 0.2;

    /** The carriage under {@code body}'s feet (its centre first, then its corners), else the world. */
    static BuildFrame under(ServerLevel level, Entity body) {
        List<ManagedShip> ships = NearbyCarriages.nearestTwo(level, body.getX(), body.getY(), body.getZ(), CARRIAGE_PAD);
        if (ships.isEmpty()) return new BuildFrame(level, null);
        AABB box = body.getBoundingBox().deflate(FOOT_INSET, 0, FOOT_INSET);
        List<Vec3> feet = List.of(body.position(), new Vec3(box.minX, box.minY, box.minZ),
                new Vec3(box.minX, box.minY, box.maxZ), new Vec3(box.maxX, box.minY, box.minZ),
                new Vec3(box.maxX, box.minY, box.maxZ));
        for (Vec3 foot : feet) {
            for (ManagedShip ship : ships) {
                if (!(ship instanceof SableManagedShip sable)) continue;
                BuildFrame frame = new BuildFrame(level, sable);
                if (frame.gone()) continue;
                BlockPos cell = BlockPos.containing(frame.toFrame(foot));
                if (!frame.state(cell).isAir() || !frame.state(cell.below()).isAir()) return frame;
            }
        }
        return new BuildFrame(level, null);
    }

    /** The cell {@code body}'s legs are in: above the feet's own cell when that holds part of the floor (a slab). */
    BlockPos feetCell(Entity body) {
        Vec3 at = toFrame(body.position());
        BlockPos feet = BlockPos.containing(at.x, at.y + FEET_PROBE, at.z);
        return solid(feet) ? feet.above() : feet;
    }

    /** Its carriage has been taken away: nothing here can be read or built on any more. */
    boolean gone() {
        return ship != null && (ship.subLevel() == null || ship.subLevel().isRemoved());
    }

    boolean onCarriage() {
        return ship != null;
    }

    Vec3 toFrame(Vec3 world) {
        if (ship == null) return world;
        Vector3d v = new Vector3d(world.x, world.y, world.z);
        ship.worldToShip(v);
        return new Vec3(v.x, v.y, v.z);
    }

    Vec3 toWorld(Vec3 point) {
        if (ship == null) return point;
        Vector3d v = ship.shipToWorld(new Vector3d(point.x, point.y, point.z));
        return new Vec3(v.x, v.y, v.z);
    }

    BlockState state(BlockPos cell) {
        return ship == null ? level.getBlockState(cell) : CarriageDeck.blockInPlot(ship.subLevel().getPlot(), cell);
    }

    /** Whether a mob can stand on or bump into {@code cell}: this frame's block, or a neighbouring carriage's. */
    boolean solid(BlockPos cell) {
        return collides(state(cell)) || (ship != null && neighbourSolid(cell));
    }

    private boolean neighbourSolid(BlockPos cell) {
        Vec3 at = toWorld(Vec3.atCenterOf(cell));
        for (ManagedShip other : NearbyCarriages.nearestTwo(level, at.x, at.y, at.z, 0.5)) {
            if (other instanceof SableManagedShip sable && sable.subLevel() != ship.subLevel()
                    && collides(CarriageDeck.blockAt(other, BlockPos.containing(at)))) return true;
        }
        return false;
    }

    private static boolean collides(BlockState state) {
        return !state.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    /** Whether a block can go in {@code cell}: empty here, and nothing of the world or another carriage in it. */
    boolean free(BlockPos cell) {
        if (ship == null) {
            Vec3 at = Vec3.atCenterOf(cell);
            return level.isLoaded(cell) && state(cell).canBeReplaced()
                    && NearbyCarriages.nearestTwo(level, at.x, at.y, at.z, 0.5).stream()
                            .allMatch(s -> CarriageDeck.blockAt(s, cell).isAir());
        }
        if (CarriageDeck.chunkInPlot(ship.subLevel().getPlot(), cell) == null) return false;
        return state(cell).isAir() && !neighbourSolid(cell)
                && level.getBlockState(BlockPos.containing(toWorld(Vec3.atCenterOf(cell)))).canBeReplaced();
    }

    /** The cell's box in the world. */
    AABB worldBox(BlockPos cell) {
        return AABB.ofSize(toWorld(Vec3.atCenterOf(cell)), 1.0, 1.0, 1.0);
    }

    /** Write {@code state}; on a carriage it breaks off on terrain, like a passenger's block. */
    boolean set(BlockPos cell, BlockState state) {
        return level.setBlock(cell, state, Block.UPDATE_ALL);
    }

    /** Call once a placed block is there to stay. */
    void markPlaced(BlockPos cell) {
        if (ship != null) PlayerPlacedTrainBlocks.mark(ship.subLevel(), cell.immutable());
    }
}
