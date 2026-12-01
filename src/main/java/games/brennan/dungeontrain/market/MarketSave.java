package games.brennan.dungeontrain.market;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * Saves a player's inventory and market record to disk right now, so the two can never disagree
 * after a crash (see {@link MarketPlayerData}).
 *
 * <p>Player files are written for everyone; a singleplayer host's inventory is read back from
 * {@code level.dat}, not their player file, so for the host {@code level.dat} is written too. No chunk
 * save: that is what makes this cheap enough to run on every trade.</p>
 */
public final class MarketSave {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MarketSave() {}

    /** True when the save went through. Server thread only. */
    public static boolean now(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        try {
            server.getPlayerList().saveAll();
            if (server.isSingleplayerOwner(player.getGameProfile())) {
                ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource().saveDataTag(
                    server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData());
            }
            return true;
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Market save failed: {}", e.toString());
            return false;
        }
    }
}
