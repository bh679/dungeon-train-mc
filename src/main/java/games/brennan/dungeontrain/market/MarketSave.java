package games.brennan.dungeontrain.market;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.mixin.PlayerListPlayerIoAccessor;
import games.brennan.dungeontrain.mixin.PlayerListSaveInvoker;
import games.brennan.dungeontrain.world.OwnerSave;
import games.brennan.dungeontrain.world.PlayerFileWriter;
import games.brennan.dungeontrain.world.WorldStorageSave;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Saves a player's inventory and market record to disk right now, so the two can never disagree
 * after a crash (see {@link MarketPlayerData}).
 *
 * <p><b>Why this stays on the server thread.</b> Every caller needs the record on disk before its next
 * step: {@link MarketEscrows#open} before the relay send, a collect and the background pass before the
 * ack. A background write would have to snapshot the player and then race vanilla's own saves of the
 * same file (autosave, logout, stop): an older snapshot landing after a newer save rolls the inventory
 * back, which loses an item or copies one. So the write stays synchronous and is kept to what the
 * invariant needs.</p>
 *
 * <p><b>What is written.</b> A guest's (or a dedicated server player's) {@code playerdata} file only,
 * not their stats or advancements files, which hold no items. A singleplayer host's inventory is read
 * back from {@code level.dat}, so for the host the full {@code PlayerList.save} still runs (the
 * integrated server's override refreshes the copy {@code level.dat} is written from; their stats and
 * advancements files, which hold no items, go to {@link PlayerFileWriter}) and then
 * {@code level.dat}, once: {@link OwnerSave#levelData} skips it when a chest saved along with the player
 * already put this very save there. Of the world only the storage blocks players used since they were last written
 * ({@link WorldStorageSave}), and nobody else's file.</p>
 *
 * <p>Each save is stamped ({@link MarketPlayerData#withStamp}) with the world id and the player's next
 * save sequence, and the sequence goes into the {@link MarketLedger} only after the player file is on
 * disk ({@link #commit}). A crash in between leaves the player file ahead of the ledger, which
 * {@link MarketLedger#admits}; the other way round (a player file older than the ledger) is what a
 * restored backup looks like. The ledger's own write happens off this thread ({@link MarketLedger#record});
 * it is on disk before any relay call, because every one goes through {@link MarketClient#mutate} and so
 * {@link MarketLedger#next}.</p>
 */
public final class MarketSave {

    private static final Logger LOGGER = LogUtils.getLogger();

    /**
     * The market record each online player last saved successfully. Records are immutable, so the same
     * instance still set on the player means nothing in it changed since: {@link #isSaved}. Weak keys:
     * a player who leaves (or a closed world's players) drop out. Server thread only.
     */
    private static final Map<ServerPlayer, MarketPlayerData> SAVED = new WeakHashMap<>();

    private MarketSave() {}

    /** True when the save went through. Server thread only. */
    public static boolean now(ServerPlayer player) {
        return now(player, MarketService.ledger());
    }

    /**
     * True when the market record set on {@code player} is the one this class last saved, so whatever it
     * holds (delivered tokens, escrows) is already on disk and needs no second save before an ack.
     */
    public static boolean isSaved(ServerPlayer player) {
        MarketPlayerData last = SAVED.get(player);
        return last != null && last == MarketEscrows.data(player);
    }

    static boolean now(ServerPlayer player, @Nullable MarketLedger ledger) {
        MinecraftServer server = player.getServer();
        // First what the items came out of, or this save says they are in both.
        if (server == null || !WorldStorageSave.now(server)) return false;
        long seq = 0;
        if (ledger != null && !ledger.isClosed()) {
            MarketPlayerData data = MarketEscrows.data(player);
            seq = ledger.nextSeq(player.getUUID(), data.seq());
            MarketEscrows.setData(player, data.withStamp(ledger.worldId(), seq));
        }
        MarketPlayerData written = MarketEscrows.data(player);
        boolean ok = commit(ledger, player.getUUID(), seq, () -> write(server, player));
        if (ok) SAVED.put(player, written);
        else SAVED.remove(player);
        return ok;
    }

    /**
     * Run {@code write}, then (only if it returned) record {@code seq} in the ledger. A failed write
     * records nothing and answers false, so no caller sends or acks on it. Pure ordering seam.
     */
    static boolean commit(@Nullable MarketLedger ledger, UUID player, long seq, Runnable write) {
        try {
            write.run();
        } catch (RuntimeException e) {
            LOGGER.warn("[DungeonTrain] Market save failed: {}", e.toString());
            return false;
        }
        if (seq > 0 && ledger != null) ledger.record(player, seq);
        return true;
    }

    private static void write(MinecraftServer server, ServerPlayer player) {
        if (server.isSingleplayerOwner(player.getGameProfile())) {
            PlayerFileWriter.deferringRecords(
                () -> ((PlayerListSaveInvoker) server.getPlayerList()).dungeontrain$save(player));
            // Once per save: a chest saved along with the player may have put it there already.
            OwnerSave.levelData(server);
        } else {
            ((PlayerListPlayerIoAccessor) server.getPlayerList()).dungeontrain$playerIo().save(player);
        }
    }
}
