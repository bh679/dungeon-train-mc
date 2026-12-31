package games.brennan.dungeontrain.portal;

/**
 * Which rooms this world may offer to a player from another world: the ones whose Multiplayer flag
 * is on ({@link PortalRoomLive}).
 *
 * <p>The one question to ask before a room is offered. It reads the flag and nothing else: any
 * room can be shared, so there is no fitness check.</p>
 */
public final class PortalLiveRooms {

    private PortalLiveRooms() {}

    /** Whether a stamped pair's room may be offered to another world. */
    public static boolean isLive(PortalStructure structure) {
        return isLive(structure.settings());
    }

    /** Whether a room with these settings may be offered to another world. */
    public static boolean isLive(PortalRoomSettings settings) {
        return settings.isLive();
    }
}
