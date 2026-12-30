package games.brennan.dungeontrain.archivebot.archive;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;

/**
 * Carries out a booked perk reset, or booked single reversals, when their player dies. Last in line, and never for a cancelled death (a
 * totem save is not a death), so the reset happens exactly when the death screen's perks menu opens up.
 *
 * <p>Nothing that saves a player comes after this listener. A vanilla Totem of Undying saves inside
 * {@code LivingEntity#hurt}, before there is a death event at all. Dungeon Totems (the Void Totem and the
 * rest) and DT's own tribute room visit cancel the event first in line, at {@code HIGHEST}. PlayerMob only
 * ever rolls back its own mobs. No other mod of the pack cancels a player's death (every pinned jar was
 * read, 2026-12-25). {@code ArchiveResetDeathEventsTest} holds each of those: if a save ever moves to the
 * end of the line it fails, and this must then wait until the player is known to be dead.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class ArchiveResetDeathEvents {

    private ArchiveResetDeathEvents() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        // Only ever one of the two: booking a whole reset cancels the single reversals.
        ArchiveResetEvents.applyBooked(player);
        ArchiveResetEvents.applyReversals(player);
    }
}
