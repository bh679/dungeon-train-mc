package games.brennan.dungeontrain.compat;

import games.brennan.dungeontrain.portal.PortalTwinSpace;
import games.brennan.dungeontrain.track.TrackGenerator;
import games.brennan.dungeontrain.train.CarriageStampGuard;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * When a Better Nether chair DT builds skips the seat BCLib spawns on placement
 * ({@code BclibChairStampSeatMixin}).
 *
 * <p><b>Why.</b> {@code AbstractChair.onPlace} spawns an invisible seat entity for every chair. When a
 * template is stamped, that seat reaches the player's client before the chair block does, and the
 * seat's own tick removes it client-side when it finds no chair under it. The server keeps its copy.
 * Clicking the chair then mounts the server's seat ({@code useItemOn} reuses one that is there), the
 * client never shows the player seated, and a seated player's feet sit inside the floor, so they fall
 * through it (bug TEBQKCP7). {@code useItemOn} already creates a seat when there is none, and that one
 * is sent to a client that has the chair, so a chair DT builds needs no seat until someone sits.</p>
 *
 * <p>"DT is building this" is the same three tests {@code CropBlockCarriageSurviveMixin} uses: inside a
 * {@link CarriageStampGuard} stamp, at shipyard coordinates (the Sable lift and a carriage's life), or
 * in a dimensional carriage's twin space (every room copy, whichever path wrote it). A chair a player
 * places in the ordinary world keeps its seat, as BCLib has it.</p>
 */
public final class ChairStampSeats {

    private ChairStampSeats() {}

    /** True when BCLib's placement seat should be skipped for a chair placed at {@code pos}. */
    public static boolean skipPlacementSeat(Level level, BlockPos pos) {
        if (level.isClientSide()) return false;
        return skipPlacementSeat(CarriageStampGuard.isActive(),
            TrackGenerator.isShipyardChunk(pos.getX() >> 4, pos.getZ() >> 4),
            level instanceof ServerLevel server && level.dimension().equals(Level.OVERWORLD)
                && PortalTwinSpace.isInside(server, pos.getX(), pos.getY()));
    }

    /** The rule itself: any one of DT's building tests skips the seat. */
    static boolean skipPlacementSeat(boolean stamping, boolean shipyard, boolean twinSpace) {
        return stamping || shipyard || twinSpace;
    }
}
