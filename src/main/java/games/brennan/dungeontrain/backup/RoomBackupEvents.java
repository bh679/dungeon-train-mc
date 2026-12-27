package games.brennan.dungeontrain.backup;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.portal.tribute.TributeRestoreEvents;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/** When {@link RoomBackups} sends. A join is {@code NetworkConsentSyncPacket}'s to tell, a save {@code TributeRoomStore}'s. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class RoomBackupEvents {

    private static final int CHECK_TICKS = 20;
    /** 5 min between tries at what the relay has not taken yet. */
    private static final int RETRY_TICKS = 5 * 60 * 20;

    private RoomBackupEvents() {}

    /** {@code player}'s answer on internet features arrived, a moment after they joined or as they changed it. */
    public static void onConsent(ServerPlayer player, boolean granted) {
        boolean own = player.getServer() != null && player.getServer().isSingleplayerOwner(player.getGameProfile());
        RoomBackups.get().consent(player.getUUID(), player.getGameProfile().getName(), !own, granted);
        if (own && granted && player.getServer().isSingleplayer()) games.brennan.dungeontrain.client.TributeRoomShareClient.sync();
        TributeRestoreEvents.onConsent(player, !own, granted);
    }

    @SubscribeEvent
    public static void onServerAboutToStart(ServerAboutToStartEvent event) {
        RoomBackups.get().starting();
        RoomShare.worldStarted(event.getServer().registryAccess());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        int tick = event.getServer().getTickCount();
        if (tick % CHECK_TICKS == 0) RoomBackups.get().tick(System.currentTimeMillis());
        if (tick % RETRY_TICKS == 0) RoomBackups.get().retry();
    }

    /** After {@code TributeRoomEvents} has queued the room as they leave it. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        RoomBackups.get().left(event.getEntity().getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        RoomBackups.get().stopped(PlayerBackupEvents.STOP_WAIT);
    }
}
