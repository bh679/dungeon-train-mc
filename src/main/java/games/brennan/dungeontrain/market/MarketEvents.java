package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.broker.ConsignmentScreens;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Starts and stops the market with the server, picks a seller's open visit back up at login, and every
 * 20 minutes retries what is still in flight and refreshes the trader's news cue. Every player on every
 * server runs this, so the pass is kept rare; each trade action still talks to the relay at once.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MarketEvents {

    /** First background pass this long after joining (5 s), then every {@link #EVERY_TICKS} (20 min). */
    static final int FIRST_TICK = 100;
    static final int EVERY_TICKS = 20 * 60 * 20;

    private MarketEvents() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MarketService.start(event.getServer());
        // The Riding Trader's "news for you" cue (the item they hold up for you). The UI's ConsignmentSetup sets the same function;
        // setting it twice is harmless. The opener belongs to the UI (it opens its screens).
        ConsignmentScreens.setNewsSource(MarketService::hasNewsFor);
        ConsignmentScreens.setWaitingItemSource(MarketService::waitingItemFor);
    }

    // A visit ends only when its trader despawns (BrokerEvents → MarketService.traderGone). Stopping,
    // logging out and dying leave it open; it is saved with the player and picked up again at login.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStopping(ServerStoppingEvent event) {
        MarketService.stop();
    }

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && MarketService.isOpen()) MarketService.resumeVisit(p);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            MarketService.forgetVisit(p.getUUID());
            MarketService.forgetNews(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount < FIRST_TICK || (player.tickCount - FIRST_TICK) % EVERY_TICKS != 0) return;
        if (!MarketService.isOpen()) return;
        MarketService.tick(player);
    }
}
