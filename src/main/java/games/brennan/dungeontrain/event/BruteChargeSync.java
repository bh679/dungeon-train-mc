package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.compat.BruteCharge;
import net.minecraft.world.entity.Entity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Sends a charging brute's position every tick instead of every third; see {@link BruteCharge}. */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class BruteChargeSync {

    private BruteChargeSync() {}

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        // hasImpulse makes the tracker send this tick; it clears the flag itself.
        if (!entity.level().isClientSide && BruteCharge.isCharging(entity)) entity.hasImpulse = true;
    }
}
