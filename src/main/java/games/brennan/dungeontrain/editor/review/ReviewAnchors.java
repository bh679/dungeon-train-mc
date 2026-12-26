package games.brennan.dungeontrain.editor.review;

import games.brennan.dungeontrain.portal.PortalCarriageBuilder;
import games.brennan.dungeontrain.portal.PortalCarriageLayout;
import games.brennan.dungeontrain.portal.PortalStructure;
import games.brennan.dungeontrain.portal.PortalTestSession;
import games.brennan.dungeontrain.train.CarriageDims;
import games.brennan.dungeontrain.train.CarriagePlacer;
import games.brennan.dungeontrain.train.CarriageTestSession;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.List;
import java.util.UUID;

/**
 * Where the entrance and exit panels hang in the test copy a player is standing in. Read off the running
 * test each time rather than remembered, because a re-roll can change a carriage's length and a dimensional
 * room's exit can move while they are inside.
 *
 * <p>Every test copy is walked along {@code +X}, so both panels face west, toward the player, and hang to
 * the left of the doorway line so they never block the way through.</p>
 */
final class ReviewAnchors {

    /** Blocks to the left of the doorway line. */
    private static final int SIDE = 2;
    /** Eye height above the floor blocks. */
    private static final int EYE = 2;
    /** How far into a dimensional room the entrance panel hangs, in front of where the player arrives. */
    private static final int AHEAD = 3;

    private ReviewAnchors() {}

    /** The panels of the test {@code player} is in, or none when they are in no test. */
    static List<ReviewAnchor> forTest(UUID player, CarriageDims dims) {
        CarriageTestSession.Session carriage = CarriageTestSession.get(player);
        if (carriage != null) return forCarriage(carriage, dims);
        PortalTestSession.Session room = PortalTestSession.get(player);
        return room == null ? List.of() : forRoom(room, dims);
    }

    /** The end of the flatbed the player arrives on, and beside the door at the far end of the copy. */
    private static List<ReviewAnchor> forCarriage(CarriageTestSession.Session test, CarriageDims dims) {
        boolean onLine = test.train() != null;
        BoundingBox train = onLine ? test.train() : test.box();
        int arrivalPad = onLine ? CarriagePlacer.halfPadLen(dims) : dims.length();
        int y = train.minY() + EYE;
        int z = train.minZ() + dims.width() / 2 - SIDE;
        return pair(new BlockPos(train.minX() + arrivalPad - 1, y, z), new BlockPos(train.maxX() - 1, y, z));
    }

    /** Just inside the room from the entry corridor, and just inside it from the exit corridor. */
    private static List<ReviewAnchor> forRoom(PortalTestSession.Session test, CarriageDims dims) {
        PortalStructure structure = test.structure();
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos exit = structure.exitOrigin(dims);
        // Where they arrive is a standing cell, one above the floor.
        return pair(test.arrival().offset(AHEAD, EYE - 1, -SIDE),
            exit.offset(-SIDE, layout.floorY() + EYE, layout.doorZ() - SIDE));
    }

    private static List<ReviewAnchor> pair(BlockPos entrance, BlockPos exit) {
        return List.of(new ReviewAnchor(ReviewAnchor.Spot.ENTRANCE, entrance, Direction.WEST),
            new ReviewAnchor(ReviewAnchor.Spot.EXIT, exit, Direction.WEST));
    }
}
