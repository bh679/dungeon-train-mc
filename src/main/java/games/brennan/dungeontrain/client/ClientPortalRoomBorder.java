package games.brennan.dungeontrain.client;

import games.brennan.dungeontrain.net.PortalRoomBorderPacket;

/**
 * The World Border room the server last named — the client half of {@link PortalRoomBorderPacket},
 * read by {@code PortalRoomBorderRenderer} every frame.
 *
 * <p>A place, not a state, like {@link ClientPortalRoomFog}: it says where the border stands, and
 * the renderer decides from the player each frame whether they are inside it (blue) or through it
 * (red). Cleared on logout so a border never follows a player into the next world.</p>
 */
public final class ClientPortalRoomBorder {

    /** How long the border stays red after a block is placed past the edge of the player's own tribute room. */
    static final long ALERT_MS = 3_000L;

    private static volatile PortalRoomBorderPacket region = PortalRoomBorderPacket.none();
    private static volatile long redUntilMs = Long.MIN_VALUE;

    private ClientPortalRoomBorder() {}

    /** Apply a server update. */
    public static void update(PortalRoomBorderPacket packet) {
        region = packet == null ? PortalRoomBorderPacket.none() : packet;
    }

    /** The region to draw, or {@link PortalRoomBorderPacket#none()} for nothing. */
    public static PortalRoomBorderPacket region() {
        return region;
    }

    /** Turn the border red from {@code nowMs}; each further block past the edge starts the time again. */
    public static void alert(long nowMs) {
        redUntilMs = nowMs + ALERT_MS;
    }

    /** Whether the border is still red from the last {@link #alert}. */
    public static boolean alerting(long nowMs) {
        return nowMs < redUntilMs;
    }

    /** Forget the room. Wired to logging out. */
    public static void reset() {
        region = PortalRoomBorderPacket.none();
        redUntilMs = Long.MIN_VALUE;
    }
}
