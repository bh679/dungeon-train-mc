package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Server-side, per-player mirror of each client's Train Crawl option. The client is the
 * authoritative store ({@code ClientDisplayConfig.TRAIN_CRAWL}); it seeds this mirror on login
 * and on change via {@link games.brennan.dungeontrain.net.TrainCrawlSyncPacket}.
 *
 * <p>Read by {@link games.brennan.dungeontrain.ship.sable.SubLevelPoseFit} each time the server picks a
 * player's pose.</p>
 *
 * <p>Unknown = {@code true}, the opposite of {@link BookAuthorChatMirror}: this option is on by
 * default, so a player whose sync hasn't landed (or whose client is too old to send it) keeps the
 * crawl as it always was.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TrainCrawlMirror {

    /** Per-player preference, seeded from the client sync. Absent = on. */
    private static final Map<UUID, Boolean> ENABLED = new ConcurrentHashMap<>();

    private TrainCrawlMirror() {}

    /** Seed / update the mirror from the client's sync packet. Server thread. */
    public static void set(Player player, boolean enabled) {
        if (player == null) return;
        ENABLED.put(player.getUUID(), enabled);
    }

    /** Whether low blocks on the train may drop {@code player} into a crawl. Unsynced players: yes. */
    public static boolean isEnabled(Player player) {
        if (player == null) return true;
        return !Boolean.FALSE.equals(ENABLED.get(player.getUUID()));
    }

    /** Drop a player's mirrored preference when they leave; called from {@link PlayerJoinEvents} logout. */
    public static void forget(UUID playerId) {
        if (playerId != null) {
            ENABLED.remove(playerId);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        // Nothing leaks into the next world: every client re-seeds its state on the next login.
        ENABLED.clear();
    }
}
