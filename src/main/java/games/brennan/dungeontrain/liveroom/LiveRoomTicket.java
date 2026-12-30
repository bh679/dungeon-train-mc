package games.brennan.dungeontrain.liveroom;

import java.util.Optional;

/**
 * The room ticket: a short signed pass that says who is asking, which the relay checks before it
 * pairs anyone. The website's relay signs them, one per player, good for a few minutes.
 *
 * <p>A world fetches its own when a lookup starts ({@link LiveRoomTicketFetcher}). A dev run can be
 * handed one instead, made with the relay's own {@code scripts/sign-ticket.js}:
 * {@code -PliveRoomTicket=dtr1.…} (which sets {@link #ENV}); that one is used as it is and never
 * renewed. A ticket is a secret for as long as it lasts: never log one.</p>
 */
public final class LiveRoomTicket {

    public static final String ENV = "DUNGEONTRAIN_LIVE_ROOM_TICKET";

    /** The relay's tickets start with this. */
    private static final String PREFIX = "dtr1.";
    /** A ticket is about 270 characters; a look packet has room for a little over 500. */
    private static final int MAX_LENGTH = 520;

    private LiveRoomTicket() {}

    /** The ticket in the environment, if a usable one is there. */
    public static Optional<String> fromEnvironment() {
        return usable(System.getenv(ENV));
    }

    /** {@code text} as a ticket, or empty when it cannot be one. Does not check the signature. */
    public static Optional<String> usable(String text) {
        if (text == null) return Optional.empty();
        String trimmed = text.trim();
        if (!trimmed.startsWith(PREFIX) || trimmed.length() > MAX_LENGTH) return Optional.empty();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c <= ' ' || c > '~') return Optional.empty();
        }
        return Optional.of(trimmed);
    }
}
