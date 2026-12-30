package games.brennan.dungeontrain.net;

/** Text trimming for packet senders, so a length limit on the reading side never refuses a real client. */
final class PacketText {

    private PacketText() {}

    /** {@code s} cut to at most {@code max} characters; {@code null} becomes the empty string. */
    static String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max);
    }
}
