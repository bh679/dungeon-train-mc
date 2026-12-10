package games.brennan.dungeontrain.block.dungeonchest;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.DungeonChestStore;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

/**
 * Writes staged Dungeon Chests to disk alongside the player's own save (autosave, {@code /save-all},
 * logout), and whatever is left when the server stops: after a death the world is thrown away, so the
 * chest a dead player closed is written then. See {@link DungeonChestStore}.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DungeonChestSaveEvents {

    private DungeonChestSaveEvents() {}

    @SubscribeEvent
    public static void onPlayerSave(PlayerEvent.SaveToFile event) {
        if (event.getEntity() instanceof ServerPlayer player) DungeonChestStore.DEFAULT.flush(player.getUUID());
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        DungeonChestStore.DEFAULT.flushAll();
    }
}
