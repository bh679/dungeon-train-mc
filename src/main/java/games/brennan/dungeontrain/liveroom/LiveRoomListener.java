package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.LiveRoomEvent;
import games.brennan.dungeontrain.liveroom.wire.Pose;

import java.util.List;

/** What a lookup reports. Every method is called on the server thread, never anywhere else. */
public interface LiveRoomListener {

    /** The lookup's {@link LiveRoomLookup#state()} changed. Not called for {@code CANCELLED}. */
    void onLookup(LiveRoomLookup lookup);

    /**
     * A match is being ended because this world may no longer share a room ({@code why}): a rider turned
     * Free Play or Kid mode, withdrew internet access, or the world went off-record. Called once, before
     * the session is closed, and only for a match this listener was told about. This is where the room
     * is handed to the other world and this world's result is handed in ({@link LiveRoomSession#sendResult}
     * still works afterwards). The session closes as soon as this returns, so an event sent from here may
     * not arrive. {@link #onLookup} follows with {@link LiveRoomLookup.State#GATE_CLOSED}.
     */
    default void onGateClosed(LiveRoomLookup lookup, LiveRoomSession session, LiveRoomGates.Verdict why) {}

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
