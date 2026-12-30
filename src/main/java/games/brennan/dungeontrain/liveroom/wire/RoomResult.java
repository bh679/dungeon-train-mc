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
 */
public record RoomResult(int seconds, int hitsSent, int giftsSent, int firstHit, int kill, int carriage,
                         int hitsReceived, int giftsReceived) {

    public static final int BYTES = 14;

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
    }

    static RoomResult read(ByteBuffer in) {
        return new RoomResult(WireBytes.u16(in), WireBytes.u16(in), WireBytes.u16(in), WireBytes.u8(in),
            WireBytes.u8(in), WireBytes.u16(in), WireBytes.u16(in), WireBytes.u16(in));
    }
}
