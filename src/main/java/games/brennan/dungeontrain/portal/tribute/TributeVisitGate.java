package games.brennan.dungeontrain.portal.tribute;

import games.brennan.dungeontrain.client.tributeroom.TributeTvVisit;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.UUID;

/**
 * Whether a player is in the tribute room after a death, asked from either side by what is off there:
 * wearing a Live Eye (the run is over, so there is nothing to stream) and signing books.
 *
 * <p>The server decides. The client's answer, from the visit state it is sent, only keeps it from
 * offering or predicting what the server is about to refuse.</p>
 */
public final class TributeVisitGate {

    private TributeVisitGate() {}

    /** Whether {@code entity} is a player on their visit. A client answers only for its own player. */
    public static boolean onVisit(LivingEntity entity) {
        if (!(entity instanceof Player player)) return false;
        return player.level().isClientSide ? ClientSide.onVisit(player) : onVisit(player.getUUID());
    }

    /** Server: on the visit, or logged back in and waiting for their room to stand again. */
    private static boolean onVisit(UUID player) {
        return TributeRoomVisitSessions.isVisiting(player) || TributeRoomVisitService.isResuming(player);
    }

    /** Apart, so a dedicated server never loads the client class. */
    private static final class ClientSide {
        static boolean onVisit(Player player) {
            return player.isLocalPlayer() && TributeTvVisit.isActive();
        }
    }
}
