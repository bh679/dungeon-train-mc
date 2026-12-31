package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;

/**
 * One world's own account of a finished room, handed to the relay for the matchmaking score. Each
 * side says what it did and what was done to it; the relay scores a room only when the two agree.
 *
 * @param seconds       how long the two were together
 * @param hitsSent      hits this side landed on the other
 * @param giftsSent     items this side gave the other
 * @param firstHit      {@link #NOBODY}, {@link #ME} or {@link #THEM}
 * @param kill          {@link #NOBODY}, {@link #ME} (this side killed them) or {@link #THEM}
 * @param carriage      how deep the train was at the room's door
 * @param hitsReceived  hits the other side landed on this one
 * @param giftsReceived items the other side gave this one
 * @param giftFirst     this side both gave and hit, and its first gift came before its first hit
 * @param peerGiftFirst the same for the other side, as this world saw it
 */
public record RoomResult(int seconds, int hitsSent, int giftsSent, int firstHit, int kill, int carriage,
                         int hitsReceived, int giftsReceived, boolean giftFirst, boolean peerGiftFirst) {

    /** The 14-byte account and one byte of order bits. */
    public static final int BYTES = 15;

    private static final int ORDER_MINE = 1;
    private static final int ORDER_THEIRS = 2;

    public static final int NOBODY = 0;
    public static final int ME = 1;
    public static final int THEM = 2;

    public RoomResult {
        if (firstHit < NOBODY || firstHit > THEM || kill < NOBODY || kill > THEM) {
            throw new IllegalArgumentException("firstHit and kill are 0, 1 or 2");
        }
    }

    void write(ByteBuffer out) {
        out.putShort((short) WireBytes.clampU16(seconds));
        out.putShort((short) WireBytes.clampU16(hitsSent));
        out.putShort((short) WireBytes.clampU16(giftsSent));
        out.put((byte) firstHit).put((byte) kill);
        out.putShort((short) WireBytes.clampU16(carriage));
        out.putShort((short) WireBytes.clampU16(hitsReceived));
        out.putShort((short) WireBytes.clampU16(giftsReceived));
        out.put((byte) ((giftFirst ? ORDER_MINE : 0) | (peerGiftFirst ? ORDER_THEIRS : 0)));
    }

    static RoomResult read(ByteBuffer in) {
        int seconds = WireBytes.u16(in);
        int hitsSent = WireBytes.u16(in);
        int giftsSent = WireBytes.u16(in);
        int firstHit = WireBytes.u8(in);
        int kill = WireBytes.u8(in);
        int carriage = WireBytes.u16(in);
        int hitsReceived = WireBytes.u16(in);
        int giftsReceived = WireBytes.u16(in);
        int order = WireBytes.u8(in);
        // The relay drops a result with any other bit set, so nothing else is a result here either.
        if ((order & ~(ORDER_MINE | ORDER_THEIRS)) != 0) throw new IllegalArgumentException("unknown order bits");
        return new RoomResult(seconds, hitsSent, giftsSent, firstHit, kill, carriage, hitsReceived, giftsReceived,
            (order & ORDER_MINE) != 0, (order & ORDER_THEIRS) != 0);
    }
}
