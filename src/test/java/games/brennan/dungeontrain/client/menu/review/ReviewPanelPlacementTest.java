package games.brennan.dungeontrain.client.menu.review;

import games.brennan.dungeontrain.editor.review.ReviewAnchor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a panel hangs among the blocks round its cell. */
final class ReviewPanelPlacementTest {

    private static final double HALF_W = 0.8;
    private static final double HALF_H = 0.7;
    private static final BlockPos CELL = new BlockPos(10, 60, 20);
    private static final ReviewAnchor WEST = new ReviewAnchor(ReviewAnchor.Spot.ENTRANCE, CELL, Direction.WEST);

    private static ReviewPanelPlacement among(BlockPos... solid) {
        List<AABB> blocks = Stream.of(solid).map(AABB::new).toList();
        return ReviewPanelPlacement.choose(WEST, HALF_W, HALF_H, box -> blocks.stream().noneMatch(box::intersects));
    }

    @Test
    @DisplayName("in the open it hangs in the middle of its cell, facing the reader")
    void open() {
        ReviewPanelPlacement p = among();
        assertEquals(Vec3.atCenterOf(CELL), p.centre());
        assertFalse(p.covered());
        assertTrue(p.readableFrom(p.centre().add(-3, 0, 0), 24));
        assertFalse(p.readableFrom(p.centre().add(3, 0, 0), 24), "not from behind");
        assertFalse(p.readableFrom(p.centre().add(-30, 0, 0), 24), "not from far off");
    }

    @Test
    @DisplayName("beside a wall it slides away from it, staying in line with its cell")
    void slides() {
        for (BlockPos wall : List.of(CELL.north(), CELL.south())) {
            ReviewPanelPlacement p = among(wall);
            assertFalse(p.covered());
            assertEquals(CELL.getX() + 0.5, p.centre().x, 1.0e-9);
            double away = Math.abs(p.centre().z - (wall.getZ() + 0.5));
            assertTrue(away >= 0.5 + HALF_W, "clear of the wall by " + away);
        }
    }

    @Test
    @DisplayName("with its cell filled it comes one block nearer the reader")
    void forward() {
        ReviewPanelPlacement p = among(CELL);
        assertFalse(p.covered());
        assertEquals(CELL.getX() - 0.5, p.centre().x, 1.0e-9);
    }

    @Test
    @DisplayName("with no room anywhere it stays put and is drawn over the blocks")
    void covered() {
        ReviewPanelPlacement p = among(CELL, CELL.west());
        assertTrue(p.covered());
        assertEquals(Vec3.atCenterOf(CELL), p.centre());
    }

    @Test
    @DisplayName("the entrance panel is seen through a wall from where they arrive, but not from far off")
    void throughBlocks() {
        Vec3 arrival = Vec3.atCenterOf(CELL.offset(-3, 0, 2));
        assertTrue(among().throughBlocks(arrival));
        assertFalse(among().throughBlocks(arrival.add(-6, 0, 0)));
        ReviewPanelPlacement exit = ReviewPanelPlacement.choose(
            new ReviewAnchor(ReviewAnchor.Spot.EXIT, CELL, Direction.WEST), HALF_W, HALF_H, box -> true);
        assertFalse(exit.throughBlocks(arrival));
    }
}
