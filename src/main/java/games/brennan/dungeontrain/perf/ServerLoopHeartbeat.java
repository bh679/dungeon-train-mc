package games.brennan.dungeontrain.perf;

/**
 * Counts completed passes of the server's main loop. The count moves in a singleplayer pause, when
 * the tick count does not, and stops only when the server thread is stuck. Written by the server
 * thread ({@code ServerLoopHeartbeatMixin}), read by the stall watchdog's.
 */
public final class ServerLoopHeartbeat {

    private static volatile long loops;

    private ServerLoopHeartbeat() {}

    /** The server finished a pass of its main loop. Server thread only. */
    public static void onLoopEnd() {
        // One writer at a time: the server thread of the world that is open.
        loops = loops + 1;
        ChunkPromotionLog.onLoopEnd();
    }

    public static long loops() {
        return loops;
    }
}
