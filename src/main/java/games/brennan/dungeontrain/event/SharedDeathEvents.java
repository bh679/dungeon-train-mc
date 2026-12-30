package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.player.SharedDeathToll;
import games.brennan.dungeontrain.player.SharedRun;
import games.brennan.dungeontrain.portal.tribute.TributeRoomVisitSessions;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/** When {@link SharedDeathToll} is taken: as a player's drops fall, and as their next life starts. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class SharedDeathEvents {

    private SharedDeathEvents() {}

    /** LOWEST, after every handler that reads or adds to the drops (the tribute room's kit among them). */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (SharedDeathToll.onDrops(player, event.getDrops())) event.setCanceled(true);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onExperienceDrop(LivingExperienceDropEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && SharedDeathToll.takenHere(player)) event.setCanceled(true);
    }

    /**
     * The vanilla respawn, with no tribute room between: HIGHEST, so what later handlers hand the new life
     * (the starting book) is not taken with the old one. The room's own way out asks for itself.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (TributeRoomVisitSessions.isVisiting(player.getUUID())) return;
        SharedDeathToll.startNextLife(player, true);
    }

    /** Someone joined a world whose owner lies dead: it will not end now, so what they dropped goes. */
    @SubscribeEvent
    public static void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (SharedRun.othersHere(player.getServer())) SharedDeathToll.removeLostDrops(player.getServer());
    }
}
