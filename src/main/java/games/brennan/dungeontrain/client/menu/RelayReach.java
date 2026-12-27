package games.brennan.dungeontrain.client.menu;

import java.net.URI;
import java.net.URISyntaxException;

/**
 * Whether this game can reach the Dungeon Train server right now, for the title screen's New World button.
 *
 * <p>Answers come from two places: the links fetch the title screen already makes once per session, and
 * {@link RelayReachPoller}'s small recheck. One failed answer never shows as offline: a second failure in a
 * row does ({@link #FAILS_FOR_OFFLINE}), so a single dropped request cannot flip a connected player.</p>
 *
 * <p>The rules are pure; the one piece of shared state is the latest {@link Reading}, swapped whole.</p>
 */
public final class RelayReach {

    /** What the New World button shows. */
    public enum State {
        /** No trusted answer yet (first seconds, or one failed check being asked again). */
        CHECKING,
        ONLINE,
        OFFLINE,
        /** The player has not allowed internet features: nothing is asked, so nothing is known. */
        INTERNET_OFF
    }

    /** Why the server could not be reached, as far as this computer can tell. */
    public enum Cause {
        /** The internet works, so the trouble is between here and the Dungeon Train server. */
        SERVER,
        /** No network at all: Wi-Fi off, cable out. */
        NO_NETWORK,
        /** A network is there, but nothing on the internet answers. */
        NO_INTERNET
    }

    /** The one line the button's tooltip gives as the reason for what it shows. */
    public enum Reason { NONE, CONNECTING, RECONNECTING, SERVER, INTERNET_OFF, NO_NETWORK, NO_INTERNET }

    /** Failed checks in a row before the button says offline. */
    static final int FAILS_FOR_OFFLINE = 2;
    /** Recheck while connected. */
    static final long ONLINE_RECHECK_MS = 60_000L;
    /** Recheck while offline, so the button recovers soon after the connection does. */
    static final long OFFLINE_RECHECK_MS = 15_000L;
    /** Ask again quickly after a single failure, to confirm or clear it. */
    static final long CONFIRM_RECHECK_MS = 3_000L;

    /**
     * The latest knowledge: whether any answer has ever succeeded since the last failure streak began,
     * how many checks failed in a row, and when the last answer landed (0 = none yet).
     */
    public record Reading(boolean online, int failsInRow, long lastAnswerMs) {
        static final Reading NONE = new Reading(false, 0, 0L);
    }

    private static volatile Reading reading = Reading.NONE;
    private static volatile Cause cause = Cause.SERVER;

    private RelayReach() {}

    /** The reading after one more answer. Pure. */
    static Reading after(Reading prev, boolean ok, long nowMs) {
        if (ok) return new Reading(true, 0, nowMs);
        int fails = prev.failsInRow() + 1;
        return new Reading(prev.online() && fails < FAILS_FOR_OFFLINE, fails, nowMs);
    }

    /** What to show for a reading, given the player's internet answer. Pure. */
    static State stateOf(Reading r, boolean internetAllowed) {
        if (!internetAllowed) return State.INTERNET_OFF;
        if (r.failsInRow() >= FAILS_FOR_OFFLINE) return State.OFFLINE;
        return r.online() ? State.ONLINE : State.CHECKING;
    }

    /**
     * The reason to show beside a state. While offline, a check in flight reads as reconnecting; otherwise
     * the last worked-out cause. Pure.
     */
    static Reason reasonOf(State state, Cause cause, boolean checkInFlight) {
        return switch (state) {
            case ONLINE -> Reason.NONE;
            case CHECKING -> Reason.CONNECTING;
            case INTERNET_OFF -> Reason.INTERNET_OFF;
            case OFFLINE -> {
                if (checkInFlight) yield Reason.RECONNECTING;
                yield switch (cause) {
                    case NO_NETWORK -> Reason.NO_NETWORK;
                    case NO_INTERNET -> Reason.NO_INTERNET;
                    case SERVER -> Reason.SERVER;
                };
            }
        };
    }

    /**
     * The cause from what a failed check found: whether this computer has any network, and whether anything
     * else on the internet answered. Pure.
     */
    static Cause causeOf(boolean hasNetwork, boolean internetAnswers) {
        if (!hasNetwork) return Cause.NO_NETWORK;
        return internetAnswers ? Cause.SERVER : Cause.NO_INTERNET;
    }

    /** Whether it is time to ask again. Pure. */
    static boolean recheckDue(Reading r, long nowMs) {
        if (r.lastAnswerMs() == 0L) return true;
        long wait;
        if (r.failsInRow() >= FAILS_FOR_OFFLINE) wait = OFFLINE_RECHECK_MS;
        else if (r.failsInRow() > 0) wait = CONFIRM_RECHECK_MS;
        else wait = ONLINE_RECHECK_MS;
        return nowMs - r.lastAnswerMs() >= wait;
    }

    /**
     * The relay's liveness route for a capability base URL: {@code /ping} sits one path segment above the
     * capability ({@code https://host/api/dp-relay/<cap>} gives {@code https://host/api/dp-relay/ping}). A
     * base with no path keeps its host. {@code null} when the base is not a usable http(s) URL. Pure.
     */
    static String pingUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) return null;
        try {
            URI base = new URI(baseUrl.strip());
            String scheme = base.getScheme();
            if (scheme == null || base.getRawAuthority() == null) return null;
            if (!scheme.equals("https") && !scheme.equals("http")) return null;
            String path = base.getRawPath() == null ? "" : base.getRawPath();
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            int cut = path.lastIndexOf('/');
            String parent = cut < 0 ? "" : path.substring(0, cut);
            return scheme + "://" + base.getRawAuthority() + parent + "/ping";
        } catch (URISyntaxException e) {
            return null;
        }
    }

    /** Record one answer from the relay (any thread). */
    public static void answered(boolean ok) {
        answered(ok, System.currentTimeMillis());
    }

    static synchronized void answered(boolean ok, long nowMs) {
        reading = after(reading, ok, nowMs);
    }

    public static Reading reading() {
        return reading;
    }

    /** Record why the last failed check failed (any thread). */
    public static void diagnosed(Cause found) {
        if (found != null) cause = found;
    }

    public static Cause cause() {
        return cause;
    }

    /** Test seam. */
    static synchronized void reset() {
        reading = Reading.NONE;
        cause = Cause.SERVER;
    }
}
