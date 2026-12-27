package games.brennan.dungeontrain.trader.broker;

import com.google.gson.JsonObject;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.event.NetworkConsentMirror;
import games.brennan.dungeontrain.market.MarketService;
import games.brennan.dungeontrain.trader.consign.ConsignmentMenu;
import games.brennan.dungeontrain.trader.consign.TradeReads;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Reads a Riding Trader's trades before anyone opens their window: as soon as they spawn (or load back in)
 * for every player near them, and afterwards for any player who comes near. The window then opens with its
 * rows ({@link #take}) and reads again on its own schedule, which corrects anything sold meanwhile.
 *
 * <p>Read only: no visit is opened (that is a mutate, and it decides which offers a window owns). Kept per
 * (trader, player), because a trader's picks leave out the viewer's own listings. Server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BrokerPreload {

    /** What one preload read: the player's box and the trader's rows for them. */
    public record Trades(JsonObject box, List<JsonObject> rows, @Nullable Set<String> openIds) {}

    /** Blocks from a trader at which their trades are read for a player. */
    static final double RANGE = 96.0;
    /** Ticks between checks for players who came near a trader. */
    private static final int SCAN_INTERVAL = 100;

    private static final PreloadBook<Trades> BOOK = new PreloadBook<>();
    /** Traders that joined a level since the last tick: read for the players near them next tick. */
    private static final List<BrokerEntity> JOINED = new ArrayList<>();

    private BrokerPreload() {}

    /** The trades read for this player at this trader, handed over once; null when there are none. */
    @Nullable
    public static Trades take(BrokerEntity broker, ServerPlayer player) {
        return BOOK.take(new PreloadBook.Key(broker.getUUID(), player.getUUID()), player.server.getTickCount());
    }

    /** A window closing leaves what it last showed, so it opens with that next time. */
    public static void keep(UUID trader, ServerPlayer player, Trades trades) {
        BOOK.put(new PreloadBook.Key(trader, player.getUUID()), trades, player.server.getTickCount());
    }

    @SubscribeEvent
    public static void onJoinLevel(EntityJoinLevelEvent event) {
        if (event.getEntity() instanceof BrokerEntity broker && !event.getLevel().isClientSide()) JOINED.add(broker);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (!JOINED.isEmpty()) {
            List<BrokerEntity> joined = List.copyOf(JOINED);
            JOINED.clear();
            for (BrokerEntity broker : joined) {
                if (!broker.isAlive() || !(broker.level() instanceof ServerLevel level)) continue;
                for (ServerPlayer player : level.players()) {
                    if (player.distanceToSqr(broker) <= RANGE * RANGE) preload(broker, player);
                }
            }
        }
        if (server.getTickCount() % SCAN_INTERVAL != 0) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!(player.level() instanceof ServerLevel level)) continue;
            for (BrokerEntity broker : level.getEntitiesOfClass(BrokerEntity.class,
                    player.getBoundingBox().inflate(RANGE), BrokerEntity::isAlive)) {
                preload(broker, player);
            }
        }
    }

    /** Read this trader's trades for this player, unless fresh ones are held or a read is already out. */
    static void preload(BrokerEntity broker, ServerPlayer player) {
        if (player.isSpectator() || player.containerMenu instanceof ConsignmentMenu) return;
        if (!MarketService.isOpenFor(player) || !NetworkConsentMirror.isGranted(player)) return;
        PreloadBook.Key key = new PreloadBook.Key(broker.getUUID(), player.getUUID());
        long now = player.server.getTickCount();
        if (!BOOK.due(key, now)) return;
        BOOK.begin(key);
        long seed = broker.browseSeed();
        MinecraftServer server = player.server;
        MarketService.box(player).thenCompose(box -> {
            if (!box.ok()) return java.util.concurrent.CompletableFuture.<Trades>completedFuture(null);
            JsonObject data = box.data();
            return TradeReads.read(player, seed, TradeReads.mineAndOffered(data)).thenApply(read ->
                read.result().ok() ? new Trades(data, read.rows(), read.openIds()) : null);
        }).whenComplete((trades, err) -> server.execute(() ->
            BOOK.finish(key, err == null ? trades : null, server.getTickCount())));
    }

    /** A trader removed for good takes their reads with them. Unloading isn't removal. */
    @SubscribeEvent
    public static void onLeaveLevel(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof BrokerEntity broker) || event.getLevel().isClientSide()) return;
        Entity.RemovalReason reason = broker.getRemovalReason();
        if (reason != null && reason.shouldDestroy()) BOOK.forgetTrader(broker.getUUID());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        BOOK.forgetPlayer(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        BOOK.clear();
        JOINED.clear();
    }
}
