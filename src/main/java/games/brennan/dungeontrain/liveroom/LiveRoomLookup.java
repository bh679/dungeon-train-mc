package games.brennan.dungeontrain.liveroom;

/**
 * One search for another world to share a room with. It stays open, and may be answered at any
 * moment, until {@link #cancel} or until a match ends. Read it on the server thread.
 */
public interface LiveRoomLookup {

    enum State {
        /**
         * Not looking: a gate said no, another lookup is already running, no room ticket could be
         * had, or the relay refused the ticket. The room is a normal one.
         */
        SOLO,
        /** Asked, or still getting a room ticket; the relay has not answered yet (or cannot be reached: it keeps trying, slowly). */
        LOOKING,
        /** The relay is holding the request. Someone may still turn up. */
        NOBODY_YET,
        /** Matched and both worlds are connected. This world's room is the one the other joins. */
        MATCHED_HOST,
        /** Matched into the other world's room: apply its edits before anyone sees the room. */
        MATCHED_JOINER,
        /** The other side left, went silent or never arrived. The room is a normal one again. */
        PEER_GONE,
        /** {@link #cancel} was called. */
        CANCELLED,
        /**
         * The world stopped being allowed to share a room ({@link LiveRoomGates}) while this lookup or its
         * match was open. The look was dropped, or the match ended at once. The room is a normal one.
         */
        GATE_CLOSED;

        public boolean matched() {
            return this == MATCHED_HOST || this == MATCHED_JOINER;
        }
    }

    State state();

    /** Why, in a few words, for {@link State#SOLO}, {@link State#PEER_GONE} and {@link State#GATE_CLOSED}; otherwise empty. For logs only. */
    String reason();

    /** The session while {@link State#matched()}, else null. */
    LiveRoomSession session();

    /**
     * Tell the relay whether a player is inside the room yet. Two worlds that are both already inside
     * are never matched, and a world that is inside is the host. Call it when that changes.
     */
    void inside(boolean inside);

    /** Stop looking, or leave the match. No listener call follows. Safe to call twice. */
    void cancel();

    /**
     * Look again, for a room whose match has ended while a player is still inside it: without this
     * nobody can join them again. Only after {@link State#PEER_GONE}. It opens a fresh lookup for the same
     * room with the same listener, already marked inside, and returns it; asked twice, it returns that
     * same one. In any other state nothing is sent and this lookup itself comes back: a lookup or a
     * match that is still open must never be looked for again, because the relay would end it.
     */
    default LiveRoomLookup again() {
        return this;
    }
}
