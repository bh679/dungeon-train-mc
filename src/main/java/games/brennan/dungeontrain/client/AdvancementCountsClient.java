package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.net.AdvancementCountPacket;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import org.jetbrains.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Client mirror of the counts in {@link AdvancementCountPacket}. Client thread only; cleared on logout, as
 * the server sends them again at login.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class AdvancementCountsClient {

    private static Map<ResourceLocation, AdvancementCountPacket.Entry> counts = Map.of();

    private AdvancementCountsClient() {}

    /** The count for {@code id}, or null for an advancement that has none. */
    @Nullable
    public static AdvancementCountPacket.Entry get(@Nullable ResourceLocation id) {
        return id == null ? null : counts.get(id);
    }

    public static void apply(List<AdvancementCountPacket.Entry> entries) {
        Map<ResourceLocation, AdvancementCountPacket.Entry> next = new HashMap<>(counts);
        for (AdvancementCountPacket.Entry entry : entries) next.put(entry.id(), entry);
        counts = Map.copyOf(next);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        counts = Map.of();
    }
}
