package games.brennan.dungeontrain.editor.review;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a room's entrance panel hangs, for somebody standing in the entry doorway. */
final class RoomPanelSpotTest {

    private static final BlockPos ARRIVAL = new BlockPos(17, -93, 515);

    /** Solid cells, with the entry corridor's end wall always there and its doorway open. */
    private static final class Blocks implements RoomPanelSpot.World {
        private final Set<BlockPos> solid = new HashSet<>();

        Blocks() {
            wall(0);
        }

        /** A wall {@code ahead} of the arrival with a doorway one wide and two high on the way in. */
        Blocks wall(int ahead) {
            return fill(ahead, ahead, -1, 5, -9, 9, true);
        }

        Blocks fill(int x1, int x2, int y1, int y2, int z1, int z2, boolean doorway) {
            for (BlockPos pos : BlockPos.betweenClosed(ARRIVAL.offset(x1, y1, z1), ARRIVAL.offset(x2, y2, z2))) {
                int up = pos.getY() - ARRIVAL.getY();
                if (doorway && pos.getZ() == ARRIVAL.getZ() && (up == 0 || up == 1)) continue;
                solid.add(pos.immutable());
            }
            return this;
        }

        @Override
        public boolean isFree(AABB box) {
            return solid.stream().noneMatch(pos -> new AABB(pos).intersects(box));
        }

        @Override
        public boolean sees(Vec3 from, Vec3 to) {
            return solid.stream().noneMatch(pos -> new AABB(pos).clip(from, to).isPresent());
        }
    }

    private static void assertSeenWhole(BlockPos cell, Blocks blocks) {
        Vec3 eye = Vec3.atBottomCenterOf(ARRIVAL).add(0, 1.62, 0);
        Vec3 centre = Vec3.atCenterOf(cell);
        for (int y = -1; y <= 1; y++) {
            for (int z = -1; z <= 1; z++) {
                assertTrue(blocks.sees(eye, centre.add(0, y * RoomPanelSpot.HALF_H, z * RoomPanelSpot.HALF_W)));
            }
        }
        assertTrue(cell.getZ() != ARRIVAL.getZ(), "beside the way in, not on it");
    }

    @Test
    @DisplayName("on open ground it is near, to the left")
    void open() {
        assertEquals(ARRIVAL.offset(3, 1, -2), RoomPanelSpot.choose(ARRIVAL, new Blocks()));
    }

    @Test
    @DisplayName("past the room's own wall it is further in, where the opening shows all of it")
    void behindWall() {
        Blocks room = new Blocks().wall(1);
        BlockPos cell = RoomPanelSpot.choose(ARRIVAL, room);
        assertEquals(ARRIVAL.offset(5, 1, -1), cell);
        assertSeenWhole(cell, room);
    }

    @Test
    @DisplayName("with the left taken it hangs on the right")
    void rightSide() {
        Blocks room = new Blocks().wall(1).fill(2, 9, -1, 5, -9, -1, false);
        BlockPos cell = RoomPanelSpot.choose(ARRIVAL, room);
        assertEquals(ARRIVAL.offset(5, 1, 1), cell);
        assertSeenWhole(cell, room);
    }

    @Test
    @DisplayName("over a rise it is one block higher")
    void risingGround() {
        Blocks room = new Blocks().fill(2, 9, -1, 1, -9, 9, false);
        assertEquals(ARRIVAL.offset(3, 2, -2).getY(), RoomPanelSpot.choose(ARRIVAL, room).getY());
    }

    @Test
    @DisplayName("a block put in front of it leaves it where it is; one put where it hangs does not")
    void stays() {
        Blocks room = new Blocks().wall(1);
        BlockPos cell = RoomPanelSpot.choose(ARRIVAL, room);
        room.solid.add(cell.west());
        assertTrue(RoomPanelSpot.mayStay(cell, ARRIVAL, room));
        room.solid.add(cell);
        assertFalse(RoomPanelSpot.mayStay(cell, ARRIVAL, room));
        assertFalse(RoomPanelSpot.mayStay(cell.east(100), ARRIVAL, new Blocks()), "another room's spot");
    }
}
