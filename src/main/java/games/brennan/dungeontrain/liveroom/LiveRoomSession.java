package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.LiveRoomWire;
import games.brennan.dungeontrain.liveroom.wire.Pose;
import games.brennan.dungeontrain.liveroom.wire.RoomResult;

import java.util.List;

/**
 * A match with another world. Every method returns at once and never touches the network on the
 * calling thread.
 */
public interface LiveRoomSession {

    /**
     * Is this world the host? The host's room is the one the other joins: it may already be inside,
     * and it sends its list of edits first.
     */
    boolean host();

    /**
     * 0 or 1, the relay's name for this world in the match. When both sides edit one block with the
     * same edit counter, the edit from side 1 is the one both keep.
     */
    int side();

    /** The other side's players, for their skins. */
    List<LiveRoomWire.Peer> peers();

    /** A random number both sides were given, for anything the two must roll alike. */
    int seed();

    /** False once either side has left or the other went silent. Sends are then dropped. */
    boolean open();

    /**
     * Where this side's players are now. Call as often as they move; the newest list is sent 20
     * times a second, and goes on being sent while nothing changes, which is what tells the other
     * side this world is still here.
     */
    void sendPoses(List<Pose> poses);

    /**
     * Send something that must arrive: once, and in the order sent.
     *
     * @return false when it cannot be sent: the session is closed, the event is too big, or too many
     *         are waiting on a silent partner
     */
    boolean sendEvent(LiveRoomEvent event);

    /** Walk out. The other side is told. */
    void leave();

    /**
     * Hand in this world's account of the room, for the matchmaking score. Call it once, when the
     * room is over (after {@link #leave} or after the other side went). It is sent until the relay
     * says it has it, for a few seconds at most.
     */
    void sendResult(RoomResult result);
}
