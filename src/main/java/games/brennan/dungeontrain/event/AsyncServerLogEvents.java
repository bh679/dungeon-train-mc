package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.logging.AsyncServerLog;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * Queues Dungeon Train's server log lines only while a world is running. Start-up and shutdown write
 * directly, so a hang in either leaves its last line in the file.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class AsyncServerLogEvents {

    private AsyncServerLogEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onServerStarted(ServerStartedEvent event) {
        AsyncServerLog.start();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onServerStopping(ServerStoppingEvent event) {
        AsyncServerLog.stop();
    }
}
