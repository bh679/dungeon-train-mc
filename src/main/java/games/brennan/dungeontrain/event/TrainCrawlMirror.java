package games.brennan.dungeontrain.event;

import games.brennan.dungeontrain.DungeonTrain;
import games.brennan.dungeontrain.ship.sable.TrainCrawlMode;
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
 * <p>Unknown = {@link TrainCrawlMode#ON}, the opposite of {@link BookAuthorChatMirror}: this option
 * is on by default, so a player whose sync hasn't landed (or whose client is too old to send it)
 * keeps the crawl as it always was.</p>
 */
@EventBusSubscriber(modid = DungeonTrain.MOD_ID)
public final class TrainCrawlMirror {

    /** Per-player choice, seeded from the client sync. Absent = {@link TrainCrawlMode#ON}. */
    private static final Map<UUID, TrainCrawlMode> MODE = new ConcurrentHashMap<>();

    /** Where a player's crawl entry stands on the server. */
    public enum Entry {
        /** The client is not crawling by a train: the player stays upright wherever they fit. */
        OFF,
        /** The client reported it is crawling under a train block: upright poses are refused. */
        ON,
        /** The client is upright again; the server follows, then goes back to {@link #OFF}. */
        RECOVERING
    }

    /** Players with a crawl entry running or just ended. Absent = {@link Entry#OFF}. */
    private static final Map<UUID, Entry> ENTRY = new ConcurrentHashMap<>();

    private TrainCrawlMirror() {}

    /** The client's crawl entry turned on or off ({@code TrainCrawlEntryPacket}). Server thread. */
    public static void setEntry(Player player, boolean active) {
        if (player == null) return;
        if (mode(player) != TrainCrawlMode.FIXED) return;
        if (active) {
            ENTRY.put(player.getUUID(), Entry.ON);
        } else {
            ENTRY.computeIfPresent(player.getUUID(), (id, was) -> Entry.RECOVERING);
        }
    }

    /** Where {@code player}'s crawl entry stands. */
    public static Entry entry(Player player) {
        if (player == null) return Entry.OFF;
        return ENTRY.getOrDefault(player.getUUID(), Entry.OFF);
    }

    /** The player is upright again after an entry: back to the usual pose pick. */
    public static void entryRecovered(Player player) {
        if (player != null) ENTRY.remove(player.getUUID(), Entry.RECOVERING);
    }

    /** Seed / update the mirror from the client's sync packet. Server thread. */
    public static void set(Player player, TrainCrawlMode mode) {
        if (player == null || mode == null) return;
        MODE.put(player.getUUID(), mode);
        // A crawl entry belongs to FIXED alone: leaving it mid-crawl must not strand one here.
        if (mode != TrainCrawlMode.FIXED) ENTRY.remove(player.getUUID());
    }

    /** {@code player}'s Train Crawl choice. Unsynced players: {@link TrainCrawlMode#ON}. */
    public static TrainCrawlMode mode(Player player) {
        if (player == null) return TrainCrawlMode.ON;
        return MODE.getOrDefault(player.getUUID(), TrainCrawlMode.ON);
    }

    /** Drop a player's mirrored preference when they leave; called from {@link PlayerJoinEvents} logout. */
    public static void forget(UUID playerId) {
        if (playerId != null) {
            MODE.remove(playerId);
            ENTRY.remove(playerId);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        // Nothing leaks into the next world: every client re-seeds its state on the next login.
        MODE.clear();
        ENTRY.clear();
    }
}
