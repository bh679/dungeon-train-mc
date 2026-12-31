package games.brennan.dungeontrain.liveroom;

import games.brennan.dungeontrain.liveroom.wire.RoomResult;

/**
 * Keeps one world's count of a shared room: hits and gifts each way, and which came first. The room
 * code calls it; {@link #result} is what {@link LiveRoomSession#sendResult} hands to the relay.
 *
 * <p><b>Call each method when its event is APPLIED, never when a swing or a throw starts.</b> A hit
 * counts when the other world's answer to it is applied here (sent) or when this world applies one
 * to its own player (received); a gift when the item has changed hands. Both worlds then count from
 * the same events and their two accounts agree. Call them in the order the events are applied: the
 * order is kept.</p>
 *
 * <p>Server thread only.</p>
 */
public interface LiveRoomTally {

    /** A hit by this world's player landed on the other world's player. */
    void hitSent();

    /** A hit by the other world's player landed on this world's player. */
    void hitReceived();

    /** An item this world's player gave reached the other world's player. */
    void giftSent();

    /** An item the other world's player gave reached this world's player. */
    void giftReceived();

    /**
     * This world's account of the room so far.
     *
     * @param seconds  how long the two were together
     * @param kill     {@link RoomResult#NOBODY}, {@link RoomResult#ME} or {@link RoomResult#THEM}
     * @param carriage how deep the train was at the room's door
     */
    RoomResult result(int seconds, int kill, int carriage);
}
