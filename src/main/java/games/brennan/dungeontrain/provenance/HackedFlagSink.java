package games.brennan.dungeontrain.provenance;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.Optional;
import java.util.UUID;

/**
 * Connects the hacked-item detector ({@link HackSweep}) to the hacked-item flag ({@link HackedItem}): a
 * find is marked with the permanent flag, under the detector's reason code. An item an admin cleared
 * reads as not hacked and cannot be marked, so the detector never tags it again or announces it.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class HackedFlagSink implements HackSweep.FlagSink {

    public static final HackedFlagSink INSTANCE = new HackedFlagSink();

    private HackedFlagSink() {}

    @Override
    public boolean isHacked(ItemStack stack) {
        return HackedItem.isHacked(stack);
    }

    @Override
    public Optional<String> markHacked(ItemStack stack, String reason) {
        return markHacked(stack, reason, null);
    }

    @Override
    public Optional<String> markHacked(ItemStack stack, String reason, UUID finder) {
        return Optional.ofNullable(HackedItem.markHacked(stack, reason, finder));
    }

    @SubscribeEvent
    public static void onServerStarted(ServerStartedEvent event) {
        HackSweep.installFlagSink(INSTANCE);
    }
}
