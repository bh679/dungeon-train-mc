package games.brennan.dungeontrain.liveroom;

/**
 * One search for another world to share a room with. It stays open, and may be answered at any
 * moment, until {@link #cancel} or until a match ends. Read it on the server thread.
 */
public interface LiveRoomLookup {

    enum State {
        /** Never asked: a gate said no, or another lookup is already running. The room is a normal one. */
        SOLO,
        /** Asked; the relay has not answered yet (or cannot be reached: it keeps trying, slowly). */
        LOOKING,
        /** The relay is holding the request. Someone may still turn up. */
        NOBODY_YET,
        /** Matched, and this world's room is the one the other joins: this side may already be inside. */
        MATCHED_HOST,
        /** Matched into the other world's room: apply its edits before anyone sees the room. */
        MATCHED_JOINER,
        /** The other side left or went silent. The room is a normal one again. */
        PEER_GONE,
        /** {@link #cancel} was called. */
        CANCELLED;

        public boolean matched() {
            return this == MATCHED_HOST || this == MATCHED_JOINER;
        }
    }

    State state();

    /** Why, in a few words, for {@link State#SOLO} and {@link State#PEER_GONE}; otherwise empty. For logs only. */
    String reason();

    /** The session while {@link State#matched()}, else null. */
    LiveRoomSession session();

    /** Stop looking, or leave the match. No listener call follows. Safe to call twice. */
    void cancel();
}
