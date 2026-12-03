package games.brennan.dungeontrain.compat;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.MinecraftServer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

/**
 * Builds Trade Everything's recipe-value index while the world loads, instead of on the first train
 * villager's trade roll.
 *
 * <p><b>Why.</b> Trade Everything solves every item's value up front the first time anything asks
 * ({@code RecipeValues.ensureIndexed}), and on a train that first ask is the first villager a carriage
 * spawns near the player, shortly after joining. In headless rides (Dec 2026) that one deferred entity
 * spawn cost 166-233 ms of server-thread CPU, the largest appender tick of the session; the index build
 * alone logged 52-207 ms of it. Later villagers cost nothing extra.</p>
 *
 * <p><b>Server thread, on purpose.</b> {@code ensureIndexed} is {@code synchronized}: built on a
 * background thread, a villager arriving mid-build would block the server thread on the lock. Here
 * it runs once while the world is still loading, where it is lost in the rest of start-up. It stays
 * self-refreshing: a {@code /reload} or a Trade Everything config change rebuilds on next use, as
 * before. {@code compat/GearValueProvider} calls the same method, also on the server thread only.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TradeValueWarmup {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TradeValueWarmup() {}

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        if (!ModList.get().isLoaded("tradeeverything")) return;
        long start = System.nanoTime();
        try {
            Index.build(event.getServer());
            LOGGER.info("[DungeonTrain] Trade value index built at server start in {} ms",
                (System.nanoTime() - start) / 1_000_000L);
        } catch (Throwable t) {
            // An older Trade Everything without this seam: the first villager builds it, as before.
            LOGGER.warn("[DungeonTrain] Trade value index warm-up skipped: {}", t.toString());
        }
    }

    /** Holds the Trade Everything reference, so this class loads without the mod present. */
    private static final class Index {
        static void build(MinecraftServer server) {
            games.brennan.tradeeverything.trade.RecipeValues.ensureIndexed(server);
        }
    }
}
