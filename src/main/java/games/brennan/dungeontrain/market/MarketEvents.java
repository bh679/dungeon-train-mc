package games.brennan.dungeontrain.market;

import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.broker.BrokerEntity;
import games.brennan.dungeontrain.trader.broker.ConsignmentScreens;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Starts and stops the market with the server, picks a seller's open visit back up at login, and every
 * 20 minutes retries what is still in flight and refreshes the trader's news cue. Every player on every
 * server runs this, so the pass is kept rare; each trade action still talks to the relay at once. Opening a
 * trader's window runs the same pass early (rate-limited), and closing one after a trade refreshes the cue.
 *
 * <p>Also where the trader entity tells the market what became of a trader: swept off a carriage nobody is
 * near ({@link #brokerSwept}), or back in the world ({@link EntityJoinLevelEvent}).</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MarketEvents {

    private static final Logger LOGGER = LogUtils.getLogger();

    /** First background pass this long after joining (5 s), then every {@link #EVERY_TICKS} (20 min). */
    static final int FIRST_TICK = 100;
    static final int EVERY_TICKS = 20 * 60 * 20;
    /** Fewest ticks between two early passes when a player opens a trader (1 min). */
    static final int OPENED_GAP_TICKS = 20 * 60;
    /** Fewest ticks between two cue refreshes after a window closes (10 s); a later one waits, not dropped. */
    static final int CLOSED_GAP_TICKS = 20 * 10;

    /** Server tick each player's next background pass is due: kept by UUID, so a respawn doesn't restart it. */
    private static final Map<UUID, Long> NEXT_PASS = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_OPENED = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_CLOSED = new ConcurrentHashMap<>();
    /** A cue refresh that had to wait, and the tick it is due. */
    private static final Map<UUID, Long> CLOSED_PENDING = new ConcurrentHashMap<>();

    private MarketEvents() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MarketService.start(event.getServer());
        MarketVisits.attach(event.getServer());
        // The Riding Trader's "news for you" cue (the item they hold up for you). The UI's ConsignmentSetup sets the same function;
        // setting it twice is harmless. The opener belongs to the UI (it opens its screens).
        ConsignmentScreens.setNewsSource(MarketService::hasNewsFor);
        ConsignmentScreens.setWaitingItemSource(MarketService::waitingItemFor);
    }

    // A visit ends only when its trader is gone for good (BrokerEvents → MarketService.traderGone, or found
    // gone at login or on a pass). Stopping, logging out and dying leave it open; it is saved with the
    // player and picked up again at login.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStopping(ServerStoppingEvent event) {
        MarketService.stop();
        NEXT_PASS.clear();
        LAST_OPENED.clear();
        LAST_CLOSED.clear();
        CLOSED_PENDING.clear();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer p)) return;
        NEXT_PASS.put(p.getUUID(), (long) p.server.getTickCount() + FIRST_TICK);
        if (MarketService.isOpen()) MarketService.resumeVisit(p);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            UUID id = p.getUUID();
            MarketService.forgetVisit(id);
            MarketService.forgetNews(id);
            NEXT_PASS.remove(id);
            LAST_OPENED.remove(id);
            LAST_CLOSED.remove(id);
            CLOSED_PENDING.remove(id);
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        long now = player.server.getTickCount();
        UUID id = player.getUUID();
        Long pending = CLOSED_PENDING.get(id);
        if (pending != null && now >= pending) {
            CLOSED_PENDING.remove(id);
            LAST_CLOSED.put(id, now);
            if (MarketService.isOpen()) MarketService.tick(player);
        }
        long due = NEXT_PASS.computeIfAbsent(id, k -> now + FIRST_TICK);
        if (now < due) return;
        NEXT_PASS.put(id, now + EVERY_TICKS);
        if (!MarketService.isOpen()) return;
        MarketService.tick(player);
    }

    /** A trader is in the world again (restored after a sweep, or loaded with their carriage). */
    @SubscribeEvent
    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof BrokerEntity broker)) return;
        MarketVisits.joined(broker.getUUID());
    }

    /**
     * A trader was swept off their carriage with no player near ({@code subLevel} null when the carriage
     * wasn't known): not a despawn. The visits they hold stay open, and end only if they can't come back.
     */
    public static void brokerSwept(UUID trader, String dimension, @Nullable UUID subLevel) {
        MarketVisits.markSwept(trader, dimension, subLevel);
    }

    /**
     * {@code player} opened a trader's window: retry what the market answered "try again" to, refresh the
     * held-up item and keep the visit alive now, rather than at the next 20-minute pass. Once a minute at most.
     */
    public static void traderOpened(ServerPlayer player) {
        if (player.hasDisconnected()) return;
        long now = player.server.getTickCount();
        Long last = LAST_OPENED.get(player.getUUID());
        if (last != null && now - last < OPENED_GAP_TICKS) return;
        LAST_OPENED.put(player.getUUID(), now);
        if (MarketService.isOpen()) MarketService.tick(player);
    }

    /**
     * {@code player} closed a trader's window, after a trade in it ({@code acted}): what the trader holds up
     * for them is read again (it may have been rejected, accepted, withdrawn or collected). At most once every
     * {@link #CLOSED_GAP_TICKS}; a refresh asked for sooner runs when that time is up.
     *
     * @param box the box the window read last (for the market's cue when it can take one)
     */
    public static void traderWindowClosed(ServerPlayer player, JsonObject box, boolean acted) {
        // A window closed by the player leaving: the next login's pass covers it.
        if (!acted || player.hasDisconnected()) return;
        UUID id = player.getUUID();
        long now = player.server.getTickCount();
        Long last = LAST_CLOSED.get(id);
        if (last != null && now - last < CLOSED_GAP_TICKS) {
            CLOSED_PENDING.put(id, last + CLOSED_GAP_TICKS);
            return;
        }
        LAST_CLOSED.put(id, now);
        // TODO(market session): MarketService.noteBox(id, box) would set the cue from this box with no relay read.
        if (MarketService.isOpen()) MarketService.tick(player);
    }
}
