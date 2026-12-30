package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;

import java.util.List;

/** What a lookup reports. Every method is called on the server thread, never anywhere else. */
public interface LiveRoomListener {

    /** The lookup's {@link LiveRoomLookup#state()} changed. Not called for {@code CANCELLED}. */
    void onLookup(LiveRoomLookup lookup);

    /**
     * The other side's players, newest only: a late packet is never delivered after a newer one.
     *
     * @param peerClock the sender's clock in 0.1 ms steps, for smoothing; it wraps
     */
    default void onPeerPoses(LiveRoomSession session, List<Pose> poses, long peerClock) {}

    /**
     * Something the other side did. Each arrives once, in the order it was sent.
     *
     * @param number the other side's own count for this event (16 bits, wraps)
     */
    default void onPeerEvent(LiveRoomSession session, LiveRoomEvent event, int number) {}
}
