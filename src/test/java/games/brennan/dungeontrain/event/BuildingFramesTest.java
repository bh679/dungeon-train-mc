package games.brennan.dungeontrain.event;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How far from a building frame still counts as working on it. */
class BuildingFramesTest {

    private static final List<BoundingBox> FRAMES = List.of(
        new BoundingBox(0, 100, 0, 10, 110, 10), new BoundingBox(50, 100, 0, 60, 110, 10));

    @Test
    @DisplayName("inside any frame counts")
    void inside() {
        assertTrue(BuildingFrames.withinReach(new BlockPos(5, 105, 5), FRAMES));
        assertTrue(BuildingFrames.withinReach(new BlockPos(55, 105, 5), FRAMES));
    }

    @Test
    @DisplayName("six blocks out counts on every side, seven does not")
    void reachEdges() {
        assertTrue(BuildingFrames.withinReach(new BlockPos(-6, 105, 5), FRAMES));
        assertFalse(BuildingFrames.withinReach(new BlockPos(-7, 105, 5), FRAMES));
        assertTrue(BuildingFrames.withinReach(new BlockPos(5, 116, 5), FRAMES));
        assertFalse(BuildingFrames.withinReach(new BlockPos(5, 117, 5), FRAMES));
        assertTrue(BuildingFrames.withinReach(new BlockPos(5, 105, 16), FRAMES));
        assertFalse(BuildingFrames.withinReach(new BlockPos(5, 105, 17), FRAMES));
    }

    @Test
    @DisplayName("between two frames, or with none standing, is nowhere")
    void nowhere() {
        assertFalse(BuildingFrames.withinReach(new BlockPos(30, 105, 5), FRAMES));
        assertFalse(BuildingFrames.withinReach(new BlockPos(5, 105, 5), List.of()));
    }
}
