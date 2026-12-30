package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;

import java.util.List;
import java.util.UUID;

/**
 * What a world tells the relay when it starts looking for someone to share a room with.
 *
 * @param room            the room's name: only worlds stamping the same room are paired
 * @param protocolVersion {@code DungeonTrainNet.PROTOCOL_VERSION}: only the same packet code is paired
 * @param freePlay        Free Play worlds meet only Free Play, Ranked only Ranked
 * @param carriage        how deep the train is at the room's door
 * @param players         everyone with the train, in the order their poses will be sent (slot 0 first)
 * @param ticket          the lead player's signed room ticket. Never logged.
 */
public record LiveRoomRequest(String room, String protocolVersion, boolean freePlay, int carriage, List<UUID> players,
                              String ticket) {

    public LiveRoomRequest {
        players = List.copyOf(players);
    }

    public int partySize() {
        return players.size();
    }

    /**
     * The number both sides must share on the build: the low 32 bits of the packet code version, which
     * is a hex hash. Anything else (a test's made-up version) falls back to the text's own hash.
     */
    public int buildKey() {
        String tail = protocolVersion.length() > 8 ? protocolVersion.substring(protocolVersion.length() - 8) : protocolVersion;
        try {
            return (int) Long.parseLong(tail, 16);
        } catch (NumberFormatException notHex) {
            return protocolVersion.hashCode();
        }
    }

    /** The number both sides must share on the room: a hash of its name. */
    public int roomKey() {
        return room.hashCode();
    }

    /** {@link LiveRoomWire#MODE_RANKED} or {@link LiveRoomWire#MODE_FREE_PLAY}: the relay never pairs the two. */
    public int mode() {
        return freePlay ? LiveRoomWire.MODE_FREE_PLAY : LiveRoomWire.MODE_RANKED;
    }

    /** Without the ticket: it must never reach a log. */
    @Override public String toString() {
        return "LiveRoomRequest[room=" + room + ", freePlay=" + freePlay + ", carriage=" + carriage
            + ", players=" + players.size() + "]";
    }
}
