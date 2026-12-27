package games.brennan.dungeontrain.portal.tribute;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.world.DungeonTrainWorldData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Where in a tribute room a visitor is stood: in front of its TV, or, when the owner has built there,
 * the nearest place a player fits. Never inside a block: the room is the owner's to fill as they like.
 */
public final class TributeArrivalSpot {

    private static final Logger LOGGER = LogUtils.getLogger();
    /** Half a standing player's width, and their height: the box that has to fit where they arrive. */
    private static final double HALF_WIDTH = 0.3;
    private static final double HEIGHT = 1.8;

    private TributeArrivalSpot() {}

    /** What the search asks of the world. */
    interface Space {
        /** The top of what is solid in the cell, as a height in the world; NaN when nothing is. */
        double top(int x, int y, int z);

        /** Whether nothing solid is in {@code body}. */
        boolean clear(AABB body);

        /** Whether no water or lava is in {@code body}. */
        boolean dry(AABB body);
    }

    /** The pose a visitor to the room in {@code room} arrives in: standing somewhere clear, looking at {@code screen}. */
    static TributeRoomCamera.Pose pose(ServerLevel level, BoundingBox room, TributeMainScreen.Screen screen) {
        return pose(new LevelSpace(level), room, screen, () -> TributeRoomCorridors.boxes(level,
            new BlockPos(room.minX(), room.minY(), room.minZ()),
            new Vec3i(room.getXSpan(), room.getYSpan(), room.getZSpan()),
            DungeonTrainWorldData.get(level.getServer().overworld()).dims()));
    }

    /** @param tubes the passages out of the room, always stamped empty: where to stand when the room is full */
    static TributeRoomCamera.Pose pose(Space space, BoundingBox room, TributeMainScreen.Screen screen, Supplier<List<BoundingBox>> tubes) {
        TributeRoomCamera.Pose front = TributeRoomCamera.facing(screen.blocks(), screen.facing(), room.minY());
        double feet = standY(space, front.x(), front.z(), room);
        // Aimed from where the eyes really are, so the picture is in the middle of the view.
        if (!Double.isNaN(feet)) return TributeRoomCamera.facing(screen.blocks(), screen.facing(), feet);

        TributeRoomCamera.Centre picture = TributeRoomCamera.centre(screen.blocks(), screen.facing());
        Optional<Vec3> spot = nearest(space, room, front, picture, screen.facing());
        if (spot.isEmpty()) {
            spot = tubes.get().stream()
                .flatMap(tube -> nearest(space, tube, front, picture, screen.facing()).stream())
                .min(Comparator.comparingDouble(at -> distanceSq(at.x, at.z, front)));
        }
        if (spot.isEmpty()) {
            LOGGER.warn("[DungeonTrain] tribute room: nowhere in {} or its tubes to stand", room);
            return TributeRoomCamera.facing(screen.blocks(), screen.facing(), room.minY() + 1);
        }
        Vec3 at = spot.get();
        LOGGER.info("[DungeonTrain] tribute room: no room to stand in front of the TV, standing at {} instead", at);
        float[] look = TributeRoomCamera.aim(picture, at.x, at.y + TributeRoomCamera.EYE_HEIGHT, at.z);
        return new TributeRoomCamera.Pose(at.x, at.y, at.z, look[0], look[1]);
    }

    /** The clear, dry block of {@code box} nearest {@code goal}, one that can see the picture over one behind it. */
    private static Optional<Vec3> nearest(Space space, BoundingBox box, TributeRoomCamera.Pose goal,
                                          TributeRoomCamera.Centre picture, Direction facing) {
        List<Vec3> columns = new ArrayList<>();
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) columns.add(new Vec3(x + 0.5, 0, z + 0.5));
        }
        return columns.stream()
            .sorted(Comparator.<Vec3, Boolean>comparing(at -> behind(at, picture, facing))
                .thenComparingDouble(at -> distanceSq(at.x, at.z, goal)))
            .map(at -> new Vec3(at.x, standY(space, at.x, at.z, box), at.z))
            .filter(at -> !Double.isNaN(at.y) && space.dry(body(at.x, at.y, at.z)))
            .findFirst();
    }

    private static boolean behind(Vec3 at, TributeRoomCamera.Centre picture, Direction facing) {
        return (at.x - picture.x()) * facing.getStepX() + (at.z - picture.z()) * facing.getStepZ() <= 0;
    }

    private static double distanceSq(double x, double z, TributeRoomCamera.Pose goal) {
        return (x - goal.x()) * (x - goal.x()) + (z - goal.z()) * (z - goal.z());
    }

    /**
     * The height a player at {@code x,z} stands at in {@code box}: the lowest top of anything solid in
     * the column (the floor, or a carpet, slab or table the owner built there) with a player's height of
     * room above it. Feet land on that top exactly, never a block above a carpet, so nobody arrives in
     * mid-air. NaN when the column has nowhere to stand.
     */
    static double standY(Space space, double x, double z, BoundingBox box) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        for (int y = box.minY() - 1; y < box.maxY() - 1; y++) {
            double feet = space.top(bx, y, bz);
            if (!Double.isNaN(feet) && space.clear(body(x, feet, z))) return feet;
        }
        return Double.NaN;
    }

    /** The space a player standing at {@code x,feet,z} fills. */
    private static AABB body(double x, double feet, double z) {
        return new AABB(x - HALF_WIDTH, feet, z - HALF_WIDTH, x + HALF_WIDTH, feet + HEIGHT, z + HALF_WIDTH).deflate(1.0E-4);
    }

    private record LevelSpace(ServerLevel level) implements Space {
        @Override
        public double top(int x, int y, int z) {
            BlockPos cell = new BlockPos(x, y, z);
            VoxelShape shape = level.getBlockState(cell).getCollisionShape(level, cell);
            return shape.isEmpty() ? Double.NaN : y + shape.max(Direction.Axis.Y);
        }

        @Override
        public boolean clear(AABB body) {
            return level.noCollision(body);
        }

        @Override
        public boolean dry(AABB body) {
            return !level.containsAnyLiquid(body);
        }
    }
}
