package games.brennan.dungeontrain.portal;

import games.brennan.dungeontrain.config.DungeonTrainConfig;
import games.brennan.dungeontrain.net.relay.RecentDeathsClient;

import java.util.List;

/**
 * The server's copy of the most recent deaths, downloaded once for every graveyard rather than once
 * per room copy. Nothing is asked for without the same consent the other world reads need.
 */
final class RecentDeaths {

    /** A list younger than this is used as it is; the relay keeps its own for five minutes. */
    private static final long TTL_MS = 10L * 60L * 1000L;

    /** The pause after a request before the next, answered or not. */
    private static final long RETRY_MS = 60L * 1000L;

    /** How long a request may keep a graveyard waiting before an older list will do. */
    private static final long WAIT_MS = 15L * 1000L;

    private static volatile List<RecentDeathsClient.Death> list = List.of();
    private static volatile long fetchedAtMs;
    private static volatile long askedAtMs;
    private static volatile boolean inFlight;

    private RecentDeaths() {}

    /** Ask for a fresh list, unless the one here is fresh or was asked for a moment ago. */
    static void refresh() {
        if (!DungeonTrainConfig.isWorldInfoToRelay()) return;
        long now = System.currentTimeMillis();
        if (!list.isEmpty() && now - fetchedAtMs < TTL_MS) return;
        if (now - askedAtMs < RETRY_MS) return;
        askedAtMs = now;
        inFlight = true;
        RecentDeathsClient.fetch(deaths -> {
            if (deaths != null && !deaths.isEmpty()) {
                list = deaths;
                fetchedAtMs = System.currentTimeMillis();
            }
            inFlight = false;
        });
    }

    /** The newest list there is; empty while there is none, or while a newer one is about to land. */
    static List<RecentDeathsClient.Death> current() {
        if (!DungeonTrainConfig.isWorldInfoToRelay()) return List.of();
        if (inFlight && System.currentTimeMillis() - askedAtMs < WAIT_MS) return List.of();
        return list;
    }
}
