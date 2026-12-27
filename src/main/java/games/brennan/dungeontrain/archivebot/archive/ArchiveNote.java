package games.brennan.dungeontrain.archivebot.archive;

/**
 * The few words a player types when a book fits none of the purposes ("Other"). Cleaned the same
 * way on the client, the server and the relay: control characters and formatting codes dropped, runs of spaces folded,
 * trimmed, at most {@link #MAX} characters. Free text: nothing shows it to anyone but its author.
 */
public final class ArchiveNote {

    public static final int MAX = 32;

    private ArchiveNote() {}

    public static String clean(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder();
        boolean space = false;
        for (int i = 0; i < raw.length() && out.length() < MAX; ) {
            int cp = raw.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isWhitespace(cp) || Character.isSpaceChar(cp)) {
                space = out.length() > 0;
                continue;
            }
            if (cp == '\u00a7') {
                // A Minecraft formatting code: drop the sign and the letter after it.
                if (i < raw.length()) i += Character.charCount(raw.codePointAt(i));
                continue;
            }
            if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT) continue;
            if (space) {
                out.append(' ');
                space = false;
            }
            if (out.length() + Character.charCount(cp) > MAX) break;
            out.appendCodePoint(cp);
        }
        return out.toString();
    }
}
