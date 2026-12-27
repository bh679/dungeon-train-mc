package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.DisabledItemUseGate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingEntityUseItemEvent;

/**
 * Items that do nothing in a live run ({@link DisabledItemUseGate}), on both sides: the use never starts, and one
 * already under way when the run became live is let go without its release effect.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class DisabledItemUseEvents {

    private DisabledItemUseEvents() {}

    @SubscribeEvent
    public static void onUseStart(LivingEntityUseItemEvent.Start event) {
        if (DisabledItemUseGate.blocks(event.getEntity(), event.getItem())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onUseStop(LivingEntityUseItemEvent.Stop event) {
        if (DisabledItemUseGate.blocks(event.getEntity(), event.getItem())) event.setCanceled(true);
    }
}
