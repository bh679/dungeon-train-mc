package games.brennan.dungeontrain.market;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.trader.broker.ConsignmentScreens;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Starts and stops the market with the server, closes a seller's visit when they log out or die (a
 * visit ends however the screen closes), and every 30 seconds retries what is still in flight.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class MarketEvents {

    /** First background pass this long after joining, then every {@link #EVERY_TICKS}. */
    static final int FIRST_TICK = 100;
    static final int EVERY_TICKS = 600;

    private MarketEvents() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        MarketService.start(event.getServer());
        // The Riding Trader's "news for you" cue. The UI's ConsignmentSetup sets the same function;
        // setting it twice is harmless. The opener belongs to the UI (it opens its screens).
        ConsignmentScreens.setNewsSource(MarketService::hasNewsFor);
    }

    // HIGHEST: send the visit closes while players and the server are still here.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStopping(ServerStoppingEvent event) {
        for (ServerPlayer p : event.getServer().getPlayerList().getPlayers()) {
            if (MarketService.hasOpenVisit(p)) MarketService.closeVisit(p);
        }
        MarketService.stop();
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            if (MarketService.hasOpenVisit(p)) MarketService.closeVisit(p);
            MarketService.forgetNews(p.getUUID());
        }
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p && MarketService.hasOpenVisit(p)) MarketService.closeVisit(p);
    }

    @SubscribeEvent
    public static void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.tickCount < FIRST_TICK || (player.tickCount - FIRST_TICK) % EVERY_TICKS != 0) return;
        if (!MarketService.isOpen()) return;
        MarketService.tick(player);
    }
}
