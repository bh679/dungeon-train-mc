package games.brennan.dungeontrain.combat;

import games.brennan.playermob.entity.ReachPolicy.Kind;
import games.brennan.playermob.entity.ReachPolicy.Step;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Tests for {@link MobBuildGoal#nextStep}: what a building mob does next, on a floor whose top is y=1. */
final class MobBuildGoalTest {

    private static final BlockPos FEET = new BlockPos(0, 1, 0);

    private static Set<BlockPos> floor(int fromX, int toX) {
        Set<BlockPos> out = new HashSet<>();
        for (int x = fromX; x <= toX; x++) out.add(new BlockPos(x, 0, 0));
        return out;
    }

    private static Step next(Set<BlockPos> solid, double tx, double ty, boolean hasBlocks) {
        return MobBuildGoal.nextStep(FEET, new Vec3(0.5, 1, 0.5), new Vec3(tx, ty, 0.5), solid::contains, hasBlocks);
    }

    @Test
    @DisplayName("a gap ahead gets a floor")
    void bridgesAGap() {
        assertEquals(new Step(Kind.PLACE, new BlockPos(1, 0, 0)), next(floor(-3, 0), 8.5, 1, true));
    }

    @Test
    @DisplayName("out of blocks, a gap stops it")
    void noBlocksNoBridge() {
        assertEquals(Kind.STUCK, next(floor(-3, 0), 8.5, 1, false).kind());
    }

    @Test
    @DisplayName("a target overhead gets a tower, one up and to the side gets a step")
    void goesUp() {
        assertEquals(Kind.PILLAR, next(floor(-3, 8), 0.5, 5, true).kind());
        assertEquals(new Step(Kind.PLACE, new BlockPos(1, 1, 0)), next(floor(-3, 8), 6.5, 5, true));
    }

    @Test
    @DisplayName("a wall is never broken")
    void wallStopsIt() {
        Set<BlockPos> solid = floor(-3, 8);
        solid.add(new BlockPos(1, 1, 0));
        solid.add(new BlockPos(1, 2, 0));
        assertEquals(Kind.STUCK, next(solid, 6.5, 1, true).kind());
    }

    /** A wall of {@code height} blocks right in front, with the ledge running on behind it. */
    private static Set<BlockPos> ledge(int height) {
        Set<BlockPos> solid = floor(-3, 8);
        for (int x = 1; x <= 8; x++) {
            for (int y = 1; y <= height; y++) solid.add(new BlockPos(x, y, 0));
        }
        return solid;
    }

    @Test
    @DisplayName("at the foot of a ledge with its target back from the edge, it towers up beside it")
    void towersUpBesideALedge() {
        assertEquals(Kind.PILLAR, next(ledge(4), 6.5, 5, true).kind());
        assertEquals(Kind.STUCK, next(ledge(4), 6.5, 5, false).kind());
    }

    @Test
    @DisplayName("no tower where a ceiling or a wall with no top keeps it from the ledge")
    void noPointlessTower() {
        Set<BlockPos> roofed = ledge(4);
        roofed.add(new BlockPos(0, 4, 0));
        assertEquals(Kind.STUCK, next(roofed, 6.5, 5, true).kind());
        assertEquals(Kind.STUCK, next(ledge(12), 6.5, 5, true).kind());
    }

    @Test
    @DisplayName("it steps down a short drop, never off a long one")
    void drops() {
        Set<BlockPos> shortDrop = floor(-3, 0);
        shortDrop.add(new BlockPos(1, -MobBuildGoal.MAX_DROP, 0));
        assertEquals(Kind.WALK, next(shortDrop, 4.5, -2, true).kind());
        assertEquals(Kind.STUCK, next(floor(-3, 0), 4.5, -9, true).kind());
    }
}
