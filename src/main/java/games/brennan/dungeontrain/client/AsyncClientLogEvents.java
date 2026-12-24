package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.logging.AsyncServerLog;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.GameShuttingDownEvent;

/**
 * Queues Dungeon Train's render-thread log lines from the first client tick until the game shuts
 * down, in any world or none. Loading and shutdown write directly, so a hang in either leaves its
 * last line in the file.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AsyncClientLogEvents {

    private static boolean started;

    private AsyncClientLogEvents() {}

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (started) return;
        started = true;
        AsyncServerLog.startClient();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onGameShuttingDown(GameShuttingDownEvent event) {
        AsyncServerLog.stopClient();
    }
}
