package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.editor.review.ReviewService;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Keeps Review Builds going between button presses, and clears up after it. A player who leaves mid-review
 * is put back where they came in before they are saved, so they never log in to an empty basement.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ReviewEvents {

    private ReviewEvents() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        ReviewService.tick(event.getServer());
    }

    /** Ahead of the handlers that forget the player's mode and consent. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ReviewService.leave(player);
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        ReviewService.leaveAll(event.getServer());
    }

    @SubscribeEvent
    public static void onServerStarting(ServerStartingEvent event) {
        ReviewService.reset();
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        ReviewService.reset();
    }
}
