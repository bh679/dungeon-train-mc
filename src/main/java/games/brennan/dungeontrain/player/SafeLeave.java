package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * A player taken off a multiplayer server by the game, with their run kept: the one place that
 * happens, so whatever "leaving safely" comes to mean in multiplayer is decided here.
 *
 * <p>Today it is an ordinary disconnect. The server saves the player on the way out, as it does for
 * anyone who leaves, and {@code PlayerJoinEvents} puts them back on the train when they return.
 * Bed saves are singleplayer only ({@code NapEligibility#runAllowsNap}); when multiplayer gets its
 * own, this is where an AFK leave should take one.</p>
 */
public final class SafeLeave {

    private static final Logger LOGGER = LogUtils.getLogger();

    private SafeLeave() {}

    /** {@code player} has been idle too long ({@code event/MultiplayerAfk}): disconnect them. */
    public static void afk(ServerPlayer player) {
        LOGGER.info("[DungeonTrain] Safe leave: {} disconnected for being away", player.getGameProfile().getName());
        player.connection.disconnect(Component.translatable("disconnect.dungeontrain.afk"));
    }
}
