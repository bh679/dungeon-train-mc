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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Where the entrance and exit panels hang in the test copy a player is standing in. Read off the running
 * test each time rather than remembered, because a re-roll can change a carriage's length and a dimensional
 * room's exit can move while they are inside.
 *
 * <p>Every test copy is walked along {@code +X}, so both panels face west, toward the player, and hang
 * beside the doorway line so they never block the way through.</p>
 */
final class ReviewAnchors {

    /** Blocks to the left of the doorway line. */
    private static final int SIDE = 2;
    /** Eye height above the floor blocks. */
    private static final int EYE = 2;

    private ReviewAnchors() {}

    /**
     * The panels of the test {@code player} is in, or none when they are in no test.
     *
     * @param hanging the panels as they hang now, or none on arrival. A room's entrance panel stays where it
     *                is while it can, so a block put down in front of it hides it rather than moving it
     */
    static List<ReviewAnchor> forTest(ServerPlayer player, CarriageDims dims, List<ReviewAnchor> hanging) {
        CarriageTestSession.Session carriage = CarriageTestSession.get(player.getUUID());
        if (carriage != null) return forCarriage(carriage, dims);
        PortalTestSession.Session room = PortalTestSession.get(player.getUUID());
        return room == null ? List.of() : forRoom(room, dims, spotsFor(player), hanging);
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

    /** In the room where the entry doorway shows it, and just inside the room from the exit corridor. */
    private static List<ReviewAnchor> forRoom(PortalTestSession.Session test, CarriageDims dims,
                                              RoomPanelSpot.World world, List<ReviewAnchor> hanging) {
        PortalStructure structure = test.structure();
        PortalCarriageLayout layout = PortalCarriageBuilder.layoutFor(dims, structure.kind());
        BlockPos exit = structure.exitOrigin(dims);
        BlockPos entrance = hanging.stream()
            .filter(anchor -> anchor.spot() == ReviewAnchor.Spot.ENTRANCE)
            .map(ReviewAnchor::pos)
            .filter(cell -> RoomPanelSpot.mayStay(cell, test.arrival(), world))
            .findFirst().orElseGet(() -> RoomPanelSpot.choose(test.arrival(), world));
        return pair(entrance,
            exit.offset(-SIDE, layout.floorY() + EYE, layout.doorZ() - SIDE));
    }

    private static RoomPanelSpot.World spotsFor(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        return new RoomPanelSpot.World() {
            @Override
            public boolean isFree(AABB box) {
                return ReviewSpace.isFree(level, box, player);
            }

            @Override
            public boolean sees(Vec3 from, Vec3 to) {
                // Outlines rather than what a player bumps into: tall grass and signs hide a panel too.
                return level.clip(new ClipContext(from, to, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE,
                    player)).getType() == HitResult.Type.MISS;
            }
        };
    }

    private static List<ReviewAnchor> pair(BlockPos entrance, BlockPos exit) {
        return List.of(new ReviewAnchor(ReviewAnchor.Spot.ENTRANCE, entrance, Direction.WEST),
            new ReviewAnchor(ReviewAnchor.Spot.EXIT, exit, Direction.WEST));
    }
}
