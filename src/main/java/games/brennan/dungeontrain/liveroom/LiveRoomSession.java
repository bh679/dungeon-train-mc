package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;

import java.util.List;

/**
 * A match with another world. Every method returns at once and never touches the network on the
 * calling thread.
 */
public interface LiveRoomSession {

    /**
     * Is this world the host? The two sides number their events separately, so when both edit the
     * same block at once, the host's edit is the one both keep.
     */
    boolean host();

    /** The relay's number for the room, the same on both sides. */
    int room();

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
}
