package games.brennan.dungeontrain.player;

import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * What "leaving safely" means in multiplayer, decided in one place.
 *
 * <p>Nobody leaves a shared run for free: a player who goes offline, for any reason, leaves a body on
 * the train ({@code player/leave/LeftBodyEvents}). It stands for four minutes with a player near and can be
 * killed by mobs and the world. Back inside that, they carry on in it; killed, they die when they
 * next join. {@link #leavesBody} says who that applies to.</p>
 *
 * <p>Bed saves are singleplayer only ({@code NapEligibility#runAllowsNap}); when multiplayer gets its
 * own, a body that lasts its four minutes is where one should be taken.</p>
 */
public final class SafeLeave {

    private static final Logger LOGGER = LogUtils.getLogger();

    private SafeLeave() {}

    /** {@code player} has been idle too long ({@code event/MultiplayerAfk}): disconnect them. */
    public static void afk(ServerPlayer player) {
        LOGGER.info("[DungeonTrain] Safe leave: {} disconnected for being away", player.getGameProfile().getName());
        player.connection.disconnect(Component.translatable("disconnect.dungeontrain.afk"));
    }

    /**
     * Does a player going offline leave a body behind?
     *
     * @param dedicated           the server is a dedicated one
     * @param owner               the player hosts this world (their leaving closes it)
     * @param stopping            the server is shutting down
     * @param alive               the player is alive
     * @param survival            the player is in survival or adventure mode
     * @param freePlay            the player's run is Free Play
     * @param runWorld            a train world that is neither the editor nor the Train Builder
     * @param visitingTributeRoom the player is on a tribute room visit
     * @param onTrain             the player stands on or beside a carriage
     * @param peaceful            the world is on Peaceful, where a body cannot exist
     * @param deathOwed           an earlier body of theirs was killed and they have not died for it yet
     */
    public static boolean leavesBody(boolean dedicated, boolean owner, boolean stopping, boolean alive,
                                     boolean survival, boolean freePlay, boolean runWorld,
                                     boolean visitingTributeRoom, boolean onTrain, boolean peaceful,
                                     boolean deathOwed) {
        boolean shared = dedicated || !owner;
        return shared && !stopping && alive && survival && !freePlay && runWorld
            && !visitingTributeRoom && onTrain && !peaceful && !deathOwed;
    }
}
