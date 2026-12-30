package games.brennan.dungeontrain.net;

import games.brennan.dungeontrain.DungeonTrain;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * How many build previews one player may have the server fetching at once. Each is a relay round trip
 * and a conversion on the server thread. The client keeps three out, so only a client that ignores its
 * own limit meets this one. Thread-safe: slots are freed from the relay call's thread.
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
final class PreviewSlots {

    /** Above the client's three, with room for asks left over from a screen just closed. */
    static final int MAX_PER_PLAYER = 8;

    static final PreviewSlots SHARED = new PreviewSlots();

    private final Map<UUID, Integer> taken = new HashMap<>();

    /** Take a slot; false when the player already has them all. A taken slot must be {@link #release}d. */
    synchronized boolean tryTake(UUID player) {
        int held = taken.getOrDefault(player, 0);
        if (held >= MAX_PER_PLAYER) return false;
        taken.put(player, held + 1);
        return true;
    }

    synchronized void release(UUID player) {
        taken.computeIfPresent(player, (id, held) -> held <= 1 ? null : held - 1);
    }

    synchronized void forget(UUID player) {
        taken.remove(player);
    }

    @SubscribeEvent
    static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        SHARED.forget(event.getEntity().getUUID());
    }
}
