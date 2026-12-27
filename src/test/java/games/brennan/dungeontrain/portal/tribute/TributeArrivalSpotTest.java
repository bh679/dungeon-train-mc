package games.brennan.dungeontrain.portal.tribute;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class TributeArrivalSpotTest {

    /** The bundled room: 11 x 11 x 13, ground up to y 2, its TV on the north wall. */
    private static final BoundingBox ROOM = new BoundingBox(0, 0, 0, 10, 10, 12);
    private static final BoundingBox TUBE = new BoundingBox(11, 2, 2, 26, 8, 10);

    /** A world of full blocks. */
    private static final class Blocks implements TributeArrivalSpot.Space {
        final Set<BlockPos> solid = new HashSet<>();
        final Set<BlockPos> wet = new HashSet<>();

        void fill(Set<BlockPos> into, int x0, int y0, int z0, int x1, int y1, int z1) {
            BlockPos.betweenClosedStream(x0, y0, z0, x1, y1, z1).map(BlockPos::immutable).forEach(into::add);
        }

        @Override public double top(int x, int y, int z) {
            return solid.contains(new BlockPos(x, y, z)) ? y + 1 : Double.NaN;
        }

        @Override public boolean clear(AABB body) {
            return solid.stream().noneMatch(pos -> body.intersects(new AABB(pos)));
        }

        @Override public boolean dry(AABB body) {
            return wet.stream().noneMatch(pos -> body.intersects(new AABB(pos)));
        }
    }

    private static Blocks room() {
        Blocks blocks = new Blocks();
        blocks.fill(blocks.solid, 0, -1, 0, 10, 2, 12);
        blocks.fill(blocks.solid, 3, 3, 1, 7, 6, 1);
        // The tube: a floor, and walls along it.
        blocks.fill(blocks.solid, 11, 2, 2, 26, 2, 10);
        blocks.fill(blocks.solid, 11, 3, 2, 26, 8, 2);
        blocks.fill(blocks.solid, 11, 3, 10, 26, 8, 10);
        return blocks;
    }

    private static TributeMainScreen.Screen screen() {
        List<TributeMainScreen.Tv> tv = TributeMainScreenTest.bundledTv();
        return TributeMainScreen.pick(tv, Set.of()).orElseThrow();
    }

    private static TributeRoomCamera.Pose arrive(Blocks blocks) {
        TributeRoomCamera.Pose pose = TributeArrivalSpot.pose(blocks, ROOM, screen(), () -> List.of(TUBE));
        AABB body = new AABB(pose.x() - 0.29, pose.y() + 0.01, pose.z() - 0.29, pose.x() + 0.29, pose.y() + 1.79, pose.z() + 0.29);
        assertTrue(blocks.clear(body), "inside a block at " + pose);
        assertFalse(blocks.clear(body.move(0, -0.1, 0)), "in mid-air at " + pose);
        return pose;
    }

    @Test
    void anOpenRoomIsEnteredInFrontOfTheTv() {
        TributeRoomCamera.Pose pose = arrive(room());
        assertEquals(5.5, pose.x(), 1e-6);
        assertEquals(3.0, pose.y(), 1e-6);
        assertEquals(4.5, pose.z(), 1e-6);
        assertEquals(180f, Math.abs(pose.yaw()), 1e-3);
    }

    @Test
    void aFilledSpotMovesToTheNearestClearOne() {
        Blocks blocks = room();
        blocks.fill(blocks.solid, 5, 3, 4, 5, 10, 4);
        TributeRoomCamera.Pose pose = arrive(blocks);
        assertEquals(3.0, pose.y(), 1e-6);
        assertEquals(1.0, Math.hypot(pose.x() - 5.5, pose.z() - 4.5), 1e-6);
    }

    @Test
    void aLowBlockInFrontIsStoodOn() {
        Blocks blocks = room();
        blocks.fill(blocks.solid, 5, 3, 4, 5, 3, 4);
        assertEquals(4.0, arrive(blocks).y(), 1e-6);
    }

    @Test
    void theNearestClearSpotIsADryOne() {
        Blocks blocks = room();
        blocks.fill(blocks.solid, 5, 3, 4, 5, 10, 4);
        blocks.fill(blocks.wet, 0, 3, 2, 10, 4, 7);
        assertTrue(arrive(blocks).z() > 8);
    }

    @Test
    void spotsThatSeeThePictureComeBeforeThoseBehindIt() {
        Blocks blocks = room();
        // Only a row behind the TV and the far corner are left open.
        blocks.fill(blocks.solid, 0, 3, 2, 10, 10, 12);
        blocks.solid.removeIf(pos -> pos.getX() == 10 && pos.getZ() == 12 && pos.getY() >= 3);
        assertEquals(12.5, arrive(blocks).z(), 1e-6);
    }

    @Test
    void aRoomPackedSolidIsEnteredFromTheTubesMouth() {
        Blocks blocks = room();
        blocks.fill(blocks.solid, 0, 3, 0, 10, 10, 12);
        TributeRoomCamera.Pose pose = arrive(blocks);
        assertEquals(11.5, pose.x(), 1e-6);
        assertEquals(3.0, pose.y(), 1e-6);
    }
}
