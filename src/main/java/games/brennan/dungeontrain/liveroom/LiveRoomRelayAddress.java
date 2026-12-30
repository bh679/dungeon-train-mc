package games.brennan.dungeontrain.liveroom;

import java.util.Optional;

/**
 * Where the live room relay is: {@code host:port}. There is no relay in production yet, so nothing
 * is compiled in. A dev run names one with {@code -PliveRoomRelay=127.0.0.1:47311} (which sets
 * {@link #ENV}); with none, no world ever looks.
 */
public record LiveRoomRelayAddress(String host, int port) {

    public static final String ENV = "DUNGEONTRAIN_LIVE_ROOM_RELAY";

    /** The address in the environment, if a usable one is there. */
    public static Optional<LiveRoomRelayAddress> fromEnvironment() {
        return parse(System.getenv(ENV));
    }

    /** {@code host:port} as an address, or empty when it is not one. */
    public static Optional<LiveRoomRelayAddress> parse(String text) {
        if (text == null) return Optional.empty();
        String trimmed = text.trim();
        int colon = trimmed.lastIndexOf(':');
        if (colon <= 0 || colon == trimmed.length() - 1) return Optional.empty();
        try {
            int port = Integer.parseInt(trimmed.substring(colon + 1));
            if (port < 1 || port > 65535) return Optional.empty();
            return Optional.of(new LiveRoomRelayAddress(trimmed.substring(0, colon), port));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }
}
