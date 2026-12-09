package games.brennan.dungeontrain.market;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.MinecraftServerStorageAccessor;
import games.brennan.dungeontrain.mixin.PlayerListSaveInvoker;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import javax.annotation.Nullable;

/**
 * Saves a player's inventory and market record to disk right now, so the two can never disagree
 * after a crash (see {@link MarketPlayerData}).
 *
 * <p>Only this player's file is written (not everyone's: this runs on every trade step, on the server
 * thread). A singleplayer host's inventory is read back from {@code level.dat}, not their player file,
 * so for the host {@code level.dat} is written too. No chunk save.</p>
 *
 * <p>Each save is stamped ({@link MarketPlayerData#withStamp}) with the world id and the player's next
 * save sequence, and the sequence goes into the {@link MarketLedger} only after the player file is on
 * disk. A crash in between leaves the player file ahead of the ledger, which {@link MarketLedger#admits};
 * the other way round (a player file older than the ledger) is what a restored backup looks like.
 * The ledger's own write happens off this thread ({@link MarketLedger#record}); it is on disk before any
 * relay call, because every one goes through {@link MarketClient#mutate} and so {@link MarketLedger#next}.</p>
 */
public final class MarketSave {

    private static final Logger LOGGER = LogUtils.getLogger();

    private MarketSave() {}

    /** True when the save went through. Server thread only. */
    public static boolean now(ServerPlayer player) {
        return now(player, MarketService.ledger());
    }

    static boolean now(ServerPlayer player, @Nullable MarketLedger ledger) {
        MinecraftServer server = player.getServer();
        if (server == null) return false;
        long seq = 0;
        if (ledger != null && !ledger.isClosed()) {
            MarketPlayerData data = MarketEscrows.data(player);
            seq = ledger.nextSeq(player.getUUID(), data.seq());
            MarketEscrows.setData(player, data.withStamp(ledger.worldId(), seq));
        }
        try {
            ((PlayerListSaveInvoker) server.getPlayerList()).dungeontrain$save(player);
            if (server.isSingleplayerOwner(player.getGameProfile())) {
                ((MinecraftServerStorageAccessor) server).dungeontrain$storageSource().saveDataTag(
                    server.registryAccess(), server.getWorldData(), server.getPlayerList().getSingleplayerData());
            }
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Market save failed: {}", e.toString());
            return false;
        }
        if (seq > 0) ledger.record(player.getUUID(), seq);
        return true;
    }
}
