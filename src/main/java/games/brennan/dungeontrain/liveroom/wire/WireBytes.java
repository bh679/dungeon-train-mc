package games.brennan.dungeontrain.liveroom.wire;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/** Small read and write helpers shared by the live room packets. */
final class WireBytes {

    /** The longest text one field may hold, in UTF-8 bytes: its length is one byte. */
    static final int MAX_TEXT_BYTES = 255;

    private WireBytes() {}

    static void putText(ByteBuffer out, String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_TEXT_BYTES) {
            throw new IllegalArgumentException("text is " + bytes.length + " bytes, the most is " + MAX_TEXT_BYTES);
        }
        out.put((byte) bytes.length);
        out.put(bytes);
    }

    static String getText(ByteBuffer in) {
        byte[] bytes = new byte[in.get() & 0xff];
        in.get(bytes);
        return new String(bytes, StandardCharsets.UTF_8);
    }

    static void putFlag(ByteBuffer out, boolean flag) {
        out.put((byte) (flag ? 1 : 0));
    }

    static boolean getFlag(ByteBuffer in) {
        return in.get() != 0;
    }

    static int u8(ByteBuffer in) {
        return in.get() & 0xff;
    }

    static int u16(ByteBuffer in) {
        return in.getShort() & 0xffff;
    }

    /** {@code value} held to what an unsigned 16-bit field can carry. */
    static int clampU16(long value) {
        return (int) Math.max(0, Math.min(0xffff, value));
    }

    /** {@code value} held to what a signed 16-bit field can carry. */
    static int clampI16(long value) {
        return (int) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
    }
}
