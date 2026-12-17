package games.brennan.dungeontrain.client.perks;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.perks.effects.warlock.PerkThrow;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;

import java.util.Set;

/**
 * Client copy of the Throwables this player has thrown in any life
 * ({@link games.brennan.dungeontrain.perks.net.ThrowsSeenSyncPacket}). Cleared on logout: the next server sends its own.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID, value = Dist.CLIENT)
public final class ThrowsSeenClient {

    private static volatile Set<PerkThrow> seen = Set.of();

    private ThrowsSeenClient() {}

    public static void set(Set<PerkThrow> kinds) {
        seen = Set.copyOf(kinds);
    }

    static boolean has(PerkThrow kind) {
        return seen.contains(kind);
    }

    @SubscribeEvent
    public static void onLoggingOut(ClientPlayerNetworkEvent.LoggingOut event) {
        seen = Set.of();
    }
}
