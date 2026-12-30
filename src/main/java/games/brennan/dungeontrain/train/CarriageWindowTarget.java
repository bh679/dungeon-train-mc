package games.brennan.dungeontrain.train;

import games.brennan.dungeontrain.config.DungeonTrainConfig;

/**
 * How many carriages to keep around a player when {@code numCarriages} is 0 (auto): enough to
 * reach the view distance both ways. Pure arithmetic so it is testable without a server
 * ({@code CarriageWindowTargetTest}).
 */
final class CarriageWindowTarget {

    /** Used when neither the player nor the server reports a view distance. */
    private static final int FALLBACK_CHUNKS = 10;
    private static final int BLOCKS_PER_CHUNK = 16;

    private CarriageWindowTarget() {}

    /**
     * The per-player window. The requested distance comes from the player's own settings, so it is
     * capped at the server's: the server never sends terrain past that, and one player on 32 chunks
     * must not make a view-distance-8 server build 50 carriages.
     *
     * @param requestedChunks the player's own render distance (0 or less when not reported yet)
     * @param serverChunks    the server's view distance (0 or less when unknown)
     * @param carriageLength  blocks per carriage
     */
    static int forPlayer(int requestedChunks, int serverChunks, int carriageLength) {
        return Math.min(DungeonTrainConfig.MAX_CARRIAGES,
            forBootstrap(effectiveChunks(requestedChunks, serverChunks), carriageLength));
    }

    /**
     * The world-load window, from the server's view distance alone (nobody has joined yet). No
     * {@link DungeonTrainConfig#MAX_CARRIAGES} ceiling: the caller caps it at Sable's tracking range.
     */
    static int forBootstrap(int serverChunks, int carriageLength) {
        int chunks = serverChunks > 0 ? serverChunks : FALLBACK_CHUNKS;
        int target = (chunks * BLOCKS_PER_CHUNK * 2) / Math.max(1, carriageLength);
        return Math.max(DungeonTrainConfig.MIN_CARRIAGES_AUTO_FLOOR, target);
    }

    /** The smaller of the two distances, or whichever one is known. */
    private static int effectiveChunks(int requestedChunks, int serverChunks) {
        if (requestedChunks <= 0) return serverChunks;
        if (serverChunks <= 0) return requestedChunks;
        return Math.min(requestedChunks, serverChunks);
    }
}
