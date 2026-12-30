package games.brennan.dungeontrain.liveroom;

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
 */
public record LiveRoomRequest(String room, String protocolVersion, boolean freePlay, int carriage, List<UUID> players) {

    public LiveRoomRequest {
        players = List.copyOf(players);
    }

    public int partySize() {
        return players.size();
    }

    /** The number both sides must share on the build: a hash of the packet code version. */
    public int buildKey() {
        return protocolVersion.hashCode();
    }

    /** The number both sides must share on the room: its name and the mode, so the modes never mix. */
    public int roomSetKey() {
        return (room + (freePlay ? "|free-play" : "|ranked")).hashCode();
    }
}
