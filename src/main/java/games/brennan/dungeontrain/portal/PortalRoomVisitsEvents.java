package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;

/**
 * Carries dimensional sub-variant visits between worlds ({@link GlobalRoomVisits}): merged in on
 * login, the cache dropped on logout, pending writes flushed when the server stops.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class PortalRoomVisitsEvents {

    private PortalRoomVisitsEvents() {}

    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) PortalRoomVisits.onLogin(player);
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        GlobalRoomVisits.evict(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        GlobalRoomVisits.flushAndClearAll();
    }
}
