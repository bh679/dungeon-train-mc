package games.brennan.dungeontrain.net;

/** Whether bytes a client sent as a photo start like a JPEG, before they are passed on as one. */
public final class JpegBytes {

    private JpegBytes() {}

    /** True when {@code bytes} open with a JPEG's start marker (FF D8 FF). */
    public static boolean isJpeg(byte[] bytes) {
        return bytes != null && bytes.length > 3
                && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF;
    }
}
