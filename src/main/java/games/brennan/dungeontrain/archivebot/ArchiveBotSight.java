package games.brennan.dungeontrain.archivebot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The geometry of what an Archive Bot can see, all in its own frame ({@link ArchiveBotFrame}): on a
 * carriage that is the plot, where the blocks really are. Pure: the caller says which cells block a ray,
 * so the tests need no level.
 *
 * <p>Sight is checked against the face of a block the bot would see, not the block's centre, so a
 * bookshelf set flush into a wall still counts when its front shows.</p>
 */
final class ArchiveBotSight {

    /** How far toward the face's corners the extra sample points sit (half a block = the corner). */
    static final double CORNER_INSET = 0.3;
    /** How far off the face a sample point sits, so it lies outside the target block. */
    static final double OFF_FACE = 0.001;
    /** Cells a single ray may cross before it is called blocked; reach is far below this. */
    static final int MAX_CELLS = 64;

    private ArchiveBotSight() {}

    /**
     * Decides whether one cell stops a ray: given the cell and the segment ({@code from}, {@code to}),
     * true when something solid in it lies on the segment.
     */
    interface Blocker {
        boolean blocks(BlockPos cell, Vec3 from, Vec3 to);
    }

    /** Every cell the segment from {@code from} to {@code to} passes through, in order (grid walk). */
    static List<BlockPos> cellsBetween(Vec3 from, Vec3 to) {
        List<BlockPos> cells = new ArrayList<>();
        int x = floor(from.x), y = floor(from.y), z = floor(from.z);
        int endX = floor(to.x), endY = floor(to.y), endZ = floor(to.z);
        double dx = to.x - from.x, dy = to.y - from.y, dz = to.z - from.z;
        int stepX = (int) Math.signum(dx);
        int stepY = (int) Math.signum(dy);
        int stepZ = (int) Math.signum(dz);
        double deltaX = stepX == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dx);
        double deltaY = stepY == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dy);
        double deltaZ = stepZ == 0 ? Double.MAX_VALUE : Math.abs(1.0 / dz);
        double maxX = stepX == 0 ? Double.MAX_VALUE : deltaX * (stepX > 0 ? x + 1 - from.x : from.x - x);
        double maxY = stepY == 0 ? Double.MAX_VALUE : deltaY * (stepY > 0 ? y + 1 - from.y : from.y - y);
        double maxZ = stepZ == 0 ? Double.MAX_VALUE : deltaZ * (stepZ > 0 ? z + 1 - from.z : from.z - z);
        cells.add(new BlockPos(x, y, z));
        while ((x != endX || y != endY || z != endZ) && cells.size() < MAX_CELLS) {
            if (maxX <= maxY && maxX <= maxZ) {
                if (maxX > 1.0) break;
                x += stepX;
                maxX += deltaX;
            } else if (maxY <= maxZ) {
                if (maxY > 1.0) break;
                y += stepY;
                maxY += deltaY;
            } else {
                if (maxZ > 1.0) break;
                z += stepZ;
                maxZ += deltaZ;
            }
            cells.add(new BlockPos(x, y, z));
        }
        return cells;
    }

    /**
     * True when nothing stops the segment: no cell it crosses, other than {@code target} itself
     * (may be null), blocks it. Too long a ray counts as blocked.
     */
    static boolean clear(Vec3 from, Vec3 to, @Nullable BlockPos target, Blocker blocker) {
        List<BlockPos> cells = cellsBetween(from, to);
        if (cells.size() >= MAX_CELLS) return false;
        for (BlockPos cell : cells) {
            if (cell.equals(target)) continue;
            if (blocker.blocks(cell, from, to)) return false;
        }
        return true;
    }

    /** The faces of {@code block} whose outer side {@code eye} is on: the only ones it can see. */
    static List<Direction> facesToward(BlockPos block, Vec3 eye) {
        List<Direction> faces = new ArrayList<>(3);
        for (Direction face : Direction.values()) {
            if (onOuterSide(block, face, eye)) faces.add(face);
        }
        return faces;
    }

    /**
     * True when {@code eye} is in front of a block facing {@code facing}: past the plane of that face.
     * A chiselled bookshelf's books are on its {@code FACING} side and nowhere else.
     */
    static boolean inFront(BlockPos block, Direction facing, Vec3 eye) {
        return onOuterSide(block, facing, eye);
    }

    /** The point at the centre of {@code face}, just outside the block. */
    static Vec3 faceCentre(BlockPos block, Direction face) {
        return new Vec3(
            block.getX() + 0.5 + face.getStepX() * (0.5 + OFF_FACE),
            block.getY() + 0.5 + face.getStepY() * (0.5 + OFF_FACE),
            block.getZ() + 0.5 + face.getStepZ() * (0.5 + OFF_FACE));
    }

    /** The centre of {@code face} and four points toward its corners, all just outside the block. */
    static List<Vec3> facePoints(BlockPos block, Direction face) {
        Vec3 centre = faceCentre(block, face);
        Direction.Axis axis = face.getAxis();
        List<Vec3> points = new ArrayList<>(5);
        points.add(centre);
        for (int a = -1; a <= 1; a += 2) {
            for (int b = -1; b <= 1; b += 2) {
                double u = a * CORNER_INSET, v = b * CORNER_INSET;
                points.add(switch (axis) {
                    case X -> centre.add(0, u, v);
                    case Y -> centre.add(u, 0, v);
                    case Z -> centre.add(u, v, 0);
                });
            }
        }
        return points;
    }

    /**
     * The first of {@code faces} of {@code block} that {@code eye} sees (some sample point on it has a
     * clear ray), or {@code null} when it sees none. Faces the eye is behind are skipped.
     */
    @Nullable
    static Direction seenFace(Vec3 eye, BlockPos block, List<Direction> faces, Blocker blocker) {
        for (Direction face : faces) {
            if (!onOuterSide(block, face, eye)) continue;
            for (Vec3 point : facePoints(block, face)) {
                if (clear(eye, point, block, blocker)) return face;
            }
        }
        return null;
    }

    private static boolean onOuterSide(BlockPos block, Direction face, Vec3 eye) {
        return switch (face) {
            case EAST -> eye.x > block.getX() + 1;
            case WEST -> eye.x < block.getX();
            case UP -> eye.y > block.getY() + 1;
            case DOWN -> eye.y < block.getY();
            case SOUTH -> eye.z > block.getZ() + 1;
            case NORTH -> eye.z < block.getZ();
        };
    }

    private static int floor(double d) {
        return (int) Math.floor(d);
    }
}
