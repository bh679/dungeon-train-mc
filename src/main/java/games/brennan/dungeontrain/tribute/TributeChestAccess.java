package games.brennan.dungeontrain.tribute;

import games.brennan.dungeontrain.portal.tribute.TributeRoomLiveEdits;
import games.brennan.dungeontrain.portal.tribute.TributeRoomRegistry;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;

/**
 * Who may open the Tribute Chest at a spot, and how far ({@link TributeChestMenu.Mode}). Only its owner:
 * the player on their own death visit, or the owner of the room standing on the train. Anyone else gets
 * nothing.
 *
 * <p>While alive, in their room on the train, the owner can put items in and take back what they put in this
 * run. What past lives left comes back through tribute vaults ({@link TributeVaultOpen}), never by hand.</p>
 *
 * <p>On a death visit with a kit (keepInventory off) the hands are a copy of the drops and are cleared on
 * the way out, so nothing may come out of the chest. In a world thrown away on death (singleplayer) the
 * copy may go in; in one that stays (a server, or a world opened to LAN) the real drops are still out
 * there, so the chest is look-only. Without a kit the hands are real, and so is the chest.</p>
 */
public final class TributeChestAccess {

    private TributeChestAccess() {}

    public static Optional<TributeChestMenu.Mode> modeFor(ServerLevel level, ServerPlayer player, BlockPos pos) {
        TributeRoomVisitSessions.Session visit = TributeRoomVisitSessions.get(player.getUUID());
        if (visit != null && visit.window().isInside(pos)) {
            return Optional.of(visitMode(visit.kitGiven(), worldThrownAway(level.getServer())));
        }
        TributeRoomRegistry.Standing standing = TributeRoomRegistry.at(level.dimension(), pos);
        if (standing != null && TributeRoomLiveEdits.isOwner(level, player, standing)) {
            return Optional.of(visit != null ? TributeChestMenu.Mode.DEPOSIT : aliveMode());
        }
        return Optional.empty();
    }

    /** Pure: a living owner's mode, in their room on the train. */
    static TributeChestMenu.Mode aliveMode() {
        return TributeChestMenu.Mode.RUN;
    }

    /** Pure: the death visit's mode. */
    static TributeChestMenu.Mode visitMode(boolean kitGiven, boolean worldThrownAway) {
        if (!kitGiven) return TributeChestMenu.Mode.FULL;
        return worldThrownAway ? TributeChestMenu.Mode.DEPOSIT : TributeChestMenu.Mode.LOOK;
    }

    private static boolean worldThrownAway(MinecraftServer server) {
        return server.isSingleplayer() && !server.isPublished();
    }
}
