package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Carries out a booked perk reset when its player dies. Last in line, and never for a cancelled death (a
 * totem save is not a death), so the reset happens exactly when the death screen's perks menu opens up.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ArchiveResetDeathEvents {

    private ArchiveResetDeathEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) ArchiveResetEvents.applyBooked(player);
    }
}
