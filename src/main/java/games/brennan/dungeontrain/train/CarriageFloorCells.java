package games.brennan.dungeontrain.train;

import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import games.brennan.dungeontrain.portal.PortalPairIndex;
import games.brennan.dungeontrain.ship.sable.CarriagePlotResolver;
import games.brennan.dungeontrain.ship.sable.SableManagedShip;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * Whether a block position is in the floor of a train carriage: the bottom layer of its box, whoever
 * put the block there. Takes the position a block event carries, which for a carriage is in plot space.
 *
 * <p>The copy of a carriage that stands beside a dimensional carriage counts too: a break there is
 * mirrored back onto the train ({@code PortalEditMirror}), so its floor is the train's floor.</p>
 */
public final class CarriageFloorCells {

    private CarriageFloorCells() {}

    public static boolean isFloor(ServerLevel level, BlockPos pos) {
        ServerSubLevel subLevel = CarriagePlotResolver.subLevelAt(level, new ChunkPos(pos));
        if (subLevel != null) {
            return SableManagedShip.driverFor(subLevel) instanceof TrainTransformProvider train
                && pos.getY() == train.getShipyardOrigin().getY();
        }
        if (PortalPairIndex.isEmpty()) return false;
        PortalPairIndex.Entry copy = PortalPairIndex.findByTwinPos(pos);
        if (copy == null) return false;
        int[] local = copy.localOfTwin(pos);
        return local != null && local[1] == 0;
    }
}
