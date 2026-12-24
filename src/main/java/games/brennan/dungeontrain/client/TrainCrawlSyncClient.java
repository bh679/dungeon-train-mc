package games.brennan.dungeontrain.client;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.config.ClientDisplayConfig;
import games.brennan.dungeontrain.net.DungeonTrainNet;
import games.brennan.dungeontrain.net.TrainCrawlSyncPacket;
import games.brennan.dungeontrain.ship.sable.SubLevelPoseFit;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.slf4j.Logger;

/**
 * Client-side sender for the Train Crawl option. Pushes
 * {@link ClientDisplayConfig#isTrainCrawlEnabled()} to the server on login, and again from
 * {@link ClientDisplayConfig#setTrainCrawl} whenever the player toggles it mid-session.
 *
 * <p>Mirrors {@link BookAuthorChatSyncClient}, no-throw around the send. A failed sync is not a
 * hole: the server's mirror defaults to ON, which is also this option's default.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class TrainCrawlSyncClient {

    private static final Logger LOGGER = LogUtils.getLogger();

    private TrainCrawlSyncClient() {}

    @SubscribeEvent
    public static void onLoggingIn(ClientPlayerNetworkEvent.LoggingIn event) {
        sendIfConnected();
    }

    /** Push the current preference to the server now, so a mid-world toggle applies from the next tick. */
    public static void syncNow() {
        sendIfConnected();
    }

    private static void sendIfConnected() {
        try {
            // The local player's own pose is picked on this side: keep its copy current as well.
            SubLevelPoseFit.setLocalCrawlEnabled(ClientDisplayConfig.isTrainCrawlEnabled());
            if (Minecraft.getInstance().getConnection() == null) return;
            DungeonTrainNet.sendToServer(
                new TrainCrawlSyncPacket(ClientDisplayConfig.isTrainCrawlEnabled()));
        } catch (Throwable t) {
            LOGGER.debug("[DungeonTrain] train crawl sync to server failed: {}", t.toString());
        }
    }
}
