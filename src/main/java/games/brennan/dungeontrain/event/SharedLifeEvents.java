package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.SharedRun;
import games.brennan.dungeontrain.registry.ModDataAttachments;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Marks a life as shared ({@link ModDataAttachments#SHARED_LIFE}) once it is: on a dedicated server
 * from its first moment, on someone's world from the moment a second player is on it. Asked on login
 * and once a second, so a guest who joins mid-life marks everyone already there. Never unmarked while
 * the life lasts; {@code AchievementEvents#resetLifeState} starts the next one clean.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SharedLifeEvents {

    private static final int CHECK_EVERY_TICKS = 20;

    private SharedLifeEvents() {}

    @SubscribeEvent
    public static void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) markAll(player.getServer());
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % CHECK_EVERY_TICKS != 0) return;
        markAll(server);
    }

    /** Mark {@code player}'s life now if it is a shared one already: a life that starts with others on. */
    public static void markNow(ServerPlayer player) {
        if (SharedRun.sharedNow(player.getServer())) player.setData(ModDataAttachments.SHARED_LIFE.get(), Boolean.TRUE);
    }

    private static void markAll(MinecraftServer server) {
        if (!SharedRun.sharedNow(server)) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.getData(ModDataAttachments.SHARED_LIFE.get())) {
                player.setData(ModDataAttachments.SHARED_LIFE.get(), Boolean.TRUE);
            }
        }
    }
}
