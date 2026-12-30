package games.brennan.dungeontrain.ship.sable;

import dev.ryanhcode.sable.api.math.LevelReusedVectors;
import dev.ryanhcode.sable.companion.math.BoundingBox3d;
import dev.ryanhcode.sable.companion.math.BoundingBox3dc;
import dev.ryanhcode.sable.companion.math.Pose3d;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SubLevelPoseFitTest {

    private static final double STANDING = 1.8;
    private static final double CROUCHING = 1.5;
    private static final double SWIMMING = 0.6;
    private static final LevelReusedVectors SINK = new LevelReusedVectors();

    /** Floor with its top at y 1, ceiling with its underside at y 3: two blocks of air. */
    private static final Predicate<BlockPos> TWO_HIGH_ROOM = pos -> pos.getY() == 0 || pos.getY() == 3;
    /** Floor with its top at y 1, ceiling with its underside at y 2: one block of air. */
    private static final Predicate<BlockPos> ONE_HIGH_GAP = pos -> pos.getY() == 0 || pos.getY() == 2;
    /** Floor, and one row of blocks at x 5 two blocks above it, in an otherwise open room. */
    private static final Predicate<BlockPos> BEAM = pos -> pos.getY() == 0 || (pos.getX() == 5 && pos.getY() == 3);

    private static Function<BlockPos, Iterator<BoundingBox3dc>> blocks(Predicate<BlockPos> solid) {
        BoundingBox3dc cube = new BoundingBox3d(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
        return pos -> solid.test(pos) ? List.of(cube).iterator() : Collections.emptyIterator();
    }

    private static AABB pose(double x, double feetY, double height) {
        return new AABB(x - 0.3, feetY, 0.2, x + 0.3, feetY + height, 0.8).deflate(1.0E-7);
    }

    private static Pose3d trainAt(double x) {
        Pose3d pose = new Pose3d();
        pose.position().set(x, 0.0, 0.0);
        return pose;
    }

    private static boolean blocked(Predicate<BlockPos> solid, AABB box) {
        return SubLevelPoseFit.blockedAtBoth(box, trainAt(0.0), trainAt(0.0), blocks(solid), SINK);
    }

    @Test
    void standingFitsUnderATwoBlockCeiling() {
        assertFalse(blocked(TWO_HIGH_ROOM, pose(4.5, 1.0, STANDING)));
        assertFalse(blocked(TWO_HIGH_ROOM, pose(4.5, 1.2, STANDING)), "head touching the ceiling at the top of a jump");
    }

    @Test
    void heightIsNeverShaved() {
        assertTrue(blocked(TWO_HIGH_ROOM, pose(4.5, 1.21, STANDING)), "head a hundredth of a block into the ceiling");
    }

    @Test
    void aOneBlockGapStillForcesACrawl() {
        assertTrue(blocked(ONE_HIGH_GAP, pose(4.5, 1.0, STANDING)));
        assertTrue(blocked(ONE_HIGH_GAP, pose(4.5, 1.0, CROUCHING)));
        assertFalse(blocked(ONE_HIGH_GAP, pose(4.5, 1.0, SWIMMING)));
    }

    @Test
    void brushingTheSideOfAnOverheadBlockIsNotStandingInIt() {
        // Mid-jump beside the beam, a sixteenth of a block into its side: where Sable's collision leaves a rider.
        assertFalse(blocked(BEAM, pose(4.7625, 1.9, STANDING)));
    }

    @Test
    void beingUnderAnOverheadBlockBeyondTheMarginRefusesThePose() {
        assertTrue(blocked(BEAM, pose(4.7 + SubLevelPoseFit.SIDE_MARGIN + 0.01, 1.9, STANDING)));
    }

    @Test
    void aBlockInTheWayAtOnlyOneEndOfTheTicksTravelDoesNotRefuse() {
        AABB box = pose(4.85, 1.9, STANDING);
        Function<BlockPos, Iterator<BoundingBox3dc>> beam = blocks(BEAM);
        assertTrue(SubLevelPoseFit.overlaps(box, trainAt(0.0), beam, SINK));
        assertFalse(SubLevelPoseFit.overlaps(box, trainAt(0.1), beam, SINK));
        assertFalse(SubLevelPoseFit.blockedAtBoth(box, trainAt(0.0), trainAt(0.1), beam, SINK));
        assertTrue(SubLevelPoseFit.blockedAtBoth(box, trainAt(0.0), trainAt(0.0), beam, SINK));
    }

    @Test
    void theServerCrawlsWhileItsClientDoesWhereverThatIs() {
        assertEquals(Boolean.TRUE, SubLevelPoseFit.followed(false, true, true));
        assertEquals(Boolean.FALSE, SubLevelPoseFit.followed(false, false, true));
        assertEquals(Boolean.TRUE, SubLevelPoseFit.followed(false, true, false), "under a block of the world");
        assertEquals(Boolean.FALSE, SubLevelPoseFit.followed(false, false, false), "under a block of the world");
    }

    @Test
    void onceTheClientIsUpTheServerFollowsByATrainAndTheGameDecidesElsewhere() {
        assertEquals(Boolean.TRUE, SubLevelPoseFit.followed(true, false, true));
        assertEquals(Boolean.TRUE, SubLevelPoseFit.followed(true, true, true));
        assertNull(SubLevelPoseFit.followed(true, false, false));
        assertNull(SubLevelPoseFit.followed(true, true, false));
    }

    @Test
    void theCrawlEntryMarginSeesABodyJustUnderTheBlock() {
        Function<BlockPos, Iterator<BoundingBox3dc>> gap = blocks(pos -> pos.getY() == 0 || (pos.getX() == 5 && pos.getY() == 2));
        double margin = TrainCrawlEntry.INSIDE_MARGIN;
        assertFalse(SubLevelPoseFit.overlaps(pose(4.7 + 0.03, 1.0, STANDING), trainAt(0.0), gap, SINK, margin),
                "flush against the face, as far in as Sable leaves a rider");
        assertTrue(SubLevelPoseFit.overlaps(pose(4.7 + TrainCrawlEntry.STANDING_PROBE, 1.0, STANDING), trainAt(0.0), gap, SINK, margin));
        assertFalse(SubLevelPoseFit.overlaps(pose(4.7 + TrainCrawlEntry.CRAWL_PROBE, 1.0, SWIMMING), trainAt(0.0), gap, SINK, margin));
    }
}
