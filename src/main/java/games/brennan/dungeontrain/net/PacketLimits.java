package games.brennan.dungeontrain.net;

import com.mojang.logging.LogUtils;
import games.brennan.dungeontrain.hack.ReportLimiter;
import org.slf4j.Logger;

import java.util.UUID;

/**
 * How often the server acts on each kind of client packet that makes it write to disk, call the relay or
 * post to Discord. One {@link ReportLimiter} per kind: per player a minute and an hour, and across all
 * players a minute. Every number sits well above what play can reach, so only a client that loops ever
 * meets one; what is past it is dropped before anything is written or sent.
 */
public enum PacketLimits {

    /** Bug report logs, by the player's own choice. A developer's log request is not counted: the server issued it. */
    BUG_LOGS(4, 20, 30),
    /** The death screen's photos: one packet per death. */
    RIDE_GALLERY(4, 60, 60),
    /** The death screen's mod recommendations, requests and flags. */
    MOD_RECOMMEND(10, 60, 120),
    /** What a "yes" to the internet question sets going. The answer itself is always taken. */
    CONSENT_GRANTED(10, 60, 300),
    /** A closed book's reading time. */
    BOOK_READ(30, 600, 600),
    /** Votes, reports, protests and boosts on community books, counted together. */
    BOOK_ACTION(30, 600, 600);

    private static final Logger LOGGER = LogUtils.getLogger();
    /** A flood must not flood the log either. */
    private static final long LOG_GAP_MS = 60_000L;

    private final int perPlayerMinute;
    private final int perPlayerHour;
    private final int globalMinute;
    private final ReportLimiter limiter;
    private long lastLogMs = Long.MIN_VALUE;

    PacketLimits(int perPlayerMinute, int perPlayerHour, int globalMinute) {
        this.perPlayerMinute = perPlayerMinute;
        this.perPlayerHour = perPlayerHour;
        this.globalMinute = globalMinute;
        this.limiter = newLimiter();
    }

    /** A fresh limiter with this kind's numbers (tests use their own, so they share no state). */
    ReportLimiter newLimiter() {
        return new ReportLimiter(perPlayerMinute, perPlayerHour, globalMinute);
    }

    /** True (and counted) when the server may act on one more of these from {@code player} now. */
    public boolean allow(UUID player) {
        long now = System.currentTimeMillis();
        if (limiter.tryAcquire(player, now)) return true;
        logDrop(player, now);
        return false;
    }

    private synchronized void logDrop(UUID player, long now) {
        if (lastLogMs != Long.MIN_VALUE && now - lastLogMs < LOG_GAP_MS) return;
        lastLogMs = now;
        LOGGER.warn("[DungeonTrain] Too many {} packets; dropping more from {}", name(), player);
    }
}
