package games.brennan.dungeontrain.cheat;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * On a shared world, who does one player's cheat reach?
 *
 * <p>Items move between players, so a cheat by somebody the server gave cheats to reaches everyone
 * (see {@link PlayerFreePlayIntegrity} and {@link SharedWorldFairPlay}). A guest with no such rights
 * can hand nobody anything, so what they do costs their own run and no one else's: otherwise any
 * guest could end everybody's Ranked run on purpose.</p>
 */
public final class ActionReach {

    private ActionReach() {}

    /**
     * Does the server trust this player to change the world for everyone: its singleplayer or LAN
     * host (cheats on or off), or someone with cheats?
     */
    public static boolean answersForWorld(ServerPlayer player) {
        return answersForWorld(isOwner(player), player.hasPermissions(OperatorIntegrity.OPERATOR_PERMISSION_LEVEL));
    }

    /**
     * The same for a command source. A source with cheat rights counts whoever triggered it: a sign
     * runs its command at that level for any player who clicks it. The console has no player.
     */
    public static boolean answersForWorld(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return answersForWorld(player != null && isOwner(player),
            source.hasPermission(OperatorIntegrity.OPERATOR_PERMISSION_LEVEL)
                || player != null && player.hasPermissions(OperatorIntegrity.OPERATOR_PERMISSION_LEVEL));
    }

    /** Pure, for unit tests. */
    static boolean answersForWorld(boolean owner, boolean hasCheats) {
        return owner || hasCheats;
    }

    /**
     * Is this the owner playing alone in their own world, not open to anyone? Only their own run is
     * at stake there, so a mistyped command still asks about Free Play as it always has.
     */
    public static boolean isAloneInOwnWorld(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return server != null
            && isAloneInOwnWorld(isOwner(player), server.isPublished(), server.getPlayerList().getPlayerCount());
    }

    /** Pure, for unit tests. The player count covers hosting mods that never publish the world to LAN. */
    static boolean isAloneInOwnWorld(boolean owner, boolean published, int playersOnline) {
        return owner && !published && playersOnline <= 1;
    }

    private static boolean isOwner(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return server != null && server.isSingleplayerOwner(player.getGameProfile());
    }
}
