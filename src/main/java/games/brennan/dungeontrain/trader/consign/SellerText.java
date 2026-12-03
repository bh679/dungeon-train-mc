package games.brennan.dungeontrain.trader.consign;

/**
 * Text a seller wrote (a listing's note, a seller's name), made safe to draw: Minecraft's font reads
 * {@code §} followed by a character as a formatting code even in a plain string, so every {@code §}
 * goes, with the character after it. Pure, for tests.
 */
public final class SellerText {

    private static final char SECTION = '§';

    private SellerText() {}

    /** {@code text} with every formatting code (and any lone {@code §}) removed; null stays null. */
    public static String plain(String text) {
        if (text == null || text.indexOf(SECTION) < 0) return text;
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == SECTION) {
                i++; // the code character after it goes too
                continue;
            }
            out.append(c);
        }
        return out.toString();
    }
}
